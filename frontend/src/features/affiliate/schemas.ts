import { z } from 'zod';
import { ACCOUNT_STATUSES, OFFER_STATUSES, PROGRAM_STATUSES, RULE_TYPES } from './options';

/**
 * 4.3 表单校验（UX 层镜像后端校验；后端仍是唯一权威）：
 * - URL：http(s)、≤2048；Landing/Tracking URL 不得含固定点击标识（gclid/clickid）；Tracking 不得含 subid/sub2id；
 * - countries：ISO 3166-1 alpha-2，≤50（逗号/空格分隔，提交前转大写去重）；
 * - currency：ISO-4217 `^[A-Z]{3}$`；
 * - 佣金规则：PERCENTAGE 0<rate≤100；FIXED_AMOUNT 0<rate≤999.999999；TIERED 不带 rate、1–20 档、连续不重叠、费率 (0,100]；日期 ISO yyyy-MM-dd 且 to≥from。
 */
const HTTP_URL = /^https?:\/\/.+/i;
const CURRENCY = /^[A-Za-z]{3}$/;
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
const CLICK_ID = /gclid|clickid/i;
const SUBID = /([?&](subid|sub2id)=|\{(subid|sub2id)\})/i;
const DECIMAL = /^\d+(\.\d{1,6})?$/;

const optionalText = (max: number, label: string) =>
  z.string().trim().max(max, `${label} 最多 ${max} 个字符`);
const requiredText = (max: number, label: string) =>
  z.string().trim().min(1, `请输入${label}`).max(max, `${label} 最多 ${max} 个字符`);
const optionalHttpUrl = (label: string) =>
  optionalText(2048, label).refine(
    (value) => value === '' || HTTP_URL.test(value),
    `${label} 必须为 http(s) 链接`,
  );
const requiredHttpUrl = (label: string) =>
  requiredText(2048, label).refine((value) => HTTP_URL.test(value), `${label} 必须为 http(s) 链接`);

/** "US, GB, de" → ['US','GB','DE']（大写去重；空 → []）。 */
export function parseCountryTokens(text: string): string[] {
  const seen = new Set<string>();
  text.split(/[\s,，]+/).forEach((token) => {
    const code = token.trim().toUpperCase();
    if (code.length > 0) seen.add(code);
  });
  return [...seen];
}

/* ---------------------------------------------------------------- 网络账号 */

export const networkAccountCreateSchema = z.object({
  networkId: z.string().min(1, '请选择平台'),
  label: requiredText(120, '账号名称'),
  externalAccountId: optionalText(255, '外部账号 ID'),
});
export type NetworkAccountCreateValues = z.infer<typeof networkAccountCreateSchema>;

export const networkAccountUpdateSchema = z.object({
  label: requiredText(120, '账号名称'),
  externalAccountId: optionalText(255, '外部账号 ID'),
  status: z.enum(ACCOUNT_STATUSES),
});
export type NetworkAccountUpdateValues = z.infer<typeof networkAccountUpdateSchema>;

/* ---------------------------------------------------------------- Programs */

export const programCreateSchema = z.object({
  networkAccountId: z.string().min(1, '请选择平台账号'),
  name: requiredText(200, 'Program 名称'),
  externalProgramId: optionalText(255, '外部 Program ID'),
  advertiserName: optionalText(200, '广告主名称'),
  programUrl: optionalHttpUrl('Program URL'),
});
export type ProgramCreateValues = z.infer<typeof programCreateSchema>;

export const programUpdateSchema = z.object({
  name: requiredText(200, 'Program 名称'),
  advertiserName: optionalText(200, '广告主名称'),
  programUrl: optionalHttpUrl('Program URL'),
  status: z.enum(PROGRAM_STATUSES),
});
export type ProgramUpdateValues = z.infer<typeof programUpdateSchema>;

/* ---------------------------------------------------------------- Offers */

const offerBaseFields = {
  name: requiredText(200, 'Offer 名称'),
  externalOfferId: optionalText(255, '外部 Offer ID'),
  description: optionalText(4000, '描述'),
  landingUrl: requiredHttpUrl('Landing URL'),
  trackingUrl: requiredHttpUrl('Tracking URL'),
  termsUrl: optionalHttpUrl('Terms URL'),
  countries: z
    .string()
    .trim()
    .refine((value) => parseCountryTokens(value).length <= 50, '最多 50 个国家')
    .refine(
      (value) => parseCountryTokens(value).every((code) => /^[A-Z]{2}$/.test(code)),
      '国家必须为 2 位 ISO 代码（如 US、GB），用逗号分隔',
    ),
  category: optionalText(80, '分类'),
  currency: z
    .string()
    .trim()
    .refine((value) => value === '' || CURRENCY.test(value), '币种必须为 3 位 ISO-4217 代码'),
};

interface OfferFieldValues {
  landingUrl: string;
  trackingUrl: string;
}

function checkOfferUrls(value: OfferFieldValues, ctx: z.RefinementCtx): void {
  if (CLICK_ID.test(value.landingUrl)) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ['landingUrl'],
      message: 'Landing URL 不能包含固定点击标识（gclid/clickid）',
    });
  }
  if (CLICK_ID.test(value.trackingUrl)) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ['trackingUrl'],
      message: 'Tracking URL 不能包含固定点击标识（gclid/clickid）',
    });
  }
  if (SUBID.test(value.trackingUrl)) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ['trackingUrl'],
      message: 'Tracking URL 不能包含 subid/sub2id 参数或占位符',
    });
  }
}

export const offerCreateSchema = z
  .object({
    programId: z.string().min(1, '请选择 Program'),
    ...offerBaseFields,
  })
  .superRefine(checkOfferUrls);
export type OfferCreateValues = z.infer<typeof offerCreateSchema>;

export const offerUpdateSchema = z
  .object({
    ...offerBaseFields,
    status: z.enum(OFFER_STATUSES),
  })
  .superRefine(checkOfferUrls);
export type OfferUpdateValues = z.infer<typeof offerUpdateSchema>;

/* ---------------------------------------------------------------- Commission rules */

export const tierInputSchema = z.object({
  fromAmount: z.string().trim().min(1, '请输入起始金额'),
  toAmount: optionalText(40, '结束金额'),
  rate: z.string().trim().min(1, '请输入费率'),
});
export type TierInputValues = z.infer<typeof tierInputSchema>;

export const commissionRuleSchema = z
  .object({
    ruleType: z.enum(RULE_TYPES),
    rate: optionalText(40, '费率'),
    currency: z.string().trim().regex(CURRENCY, '币种必须为 3 位 ISO-4217 代码'),
    effectiveFrom: z.string().trim().regex(ISO_DATE, '生效日期格式应为 YYYY-MM-DD'),
    effectiveTo: optionalText(40, '结束日期'),
    tiers: z.array(tierInputSchema).max(20, '阶梯最多 20 档'),
  })
  .superRefine((value, ctx) => {
    const issue = (path: (string | number)[], message: string) =>
      ctx.addIssue({ code: z.ZodIssueCode.custom, path, message });

    if (value.effectiveTo !== '' && !ISO_DATE.test(value.effectiveTo)) {
      issue(['effectiveTo'], '结束日期格式应为 YYYY-MM-DD');
    } else if (value.effectiveTo !== '' && value.effectiveTo < value.effectiveFrom) {
      issue(['effectiveTo'], '结束日期不能早于生效日期');
    }

    const parseDecimal = (raw: string): number | null => {
      const text = raw.trim();
      if (!DECIMAL.test(text)) return null;
      return Number(text);
    };

    if (value.ruleType === 'TIERED_PERCENTAGE') {
      if (value.rate.trim() !== '') issue(['rate'], '阶梯规则不能填写费率');
      const tiers = value.tiers;
      if (tiers.length === 0) {
        issue(['tiers'], '阶梯规则至少需要 1 档');
        return;
      }
      let previousTo: number | null = null;
      for (let index = 0; index < tiers.length; index += 1) {
        const tier = tiers[index];
        const from = parseDecimal(tier.fromAmount);
        if (from === null || from < 0) {
          issue(['tiers', index, 'fromAmount'], '起始金额必须 ≥ 0 且最多 6 位小数');
        }
        let to: number | null = null;
        if (tier.toAmount.trim() === '') {
          if (index < tiers.length - 1) {
            issue(['tiers', index, 'toAmount'], '只有最后一档可以留空结束金额');
          }
        } else {
          to = parseDecimal(tier.toAmount);
          if (to === null || to <= 0) {
            issue(['tiers', index, 'toAmount'], '结束金额必须大于 0 且最多 6 位小数');
          } else if (from !== null && to <= from) {
            issue(['tiers', index, 'toAmount'], '结束金额必须大于起始金额');
          }
        }
        if (index > 0) {
          if (previousTo === null) {
            issue(['tiers', index, 'fromAmount'], '上一档缺少结束金额，无法衔接');
          } else if (from !== null && from !== previousTo) {
            issue(
              ['tiers', index, 'fromAmount'],
              '阶梯必须连续且不重叠（起始金额应等于上一档结束金额）',
            );
          }
        }
        const tierRate = parseDecimal(tier.rate);
        if (tierRate === null || tierRate <= 0 || tierRate > 100) {
          issue(['tiers', index, 'rate'], '阶梯费率必须大于 0 且不超过 100');
        }
        previousTo = to;
      }
      return;
    }

    if (value.tiers.length > 0) issue(['tiers'], '仅阶梯规则可以填写阶梯');
    const rate = parseDecimal(value.rate);
    if (value.ruleType === 'PERCENTAGE') {
      if (rate === null || rate <= 0 || rate > 100) {
        issue(['rate'], '百分比费率必须大于 0 且不超过 100（最多 6 位小数）');
      }
    } else if (rate === null || rate <= 0) {
      issue(['rate'], '固定金额必须大于 0（最多 6 位小数）');
    } else if (rate > 999.999999) {
      issue(['rate'], '固定金额不能超过 999.999999');
    }
  });
export type CommissionRuleValues = z.infer<typeof commissionRuleSchema>;
