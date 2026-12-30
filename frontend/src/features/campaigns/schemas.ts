import { z } from 'zod';
import type {
  Campaign,
  CreateCampaignBody,
  CreatePlacementBody,
  CreateTrackingLinkBody,
  CreateTrafficSourceAccountBody,
  OfferSummary,
  Placement,
  TrackingLink,
  UpdateCampaignBody,
  UpdatePlacementBody,
  UpdateTrackingLinkBody,
} from '@/api/campaigns';
import { PLACEMENT_TYPES, TARGET_TYPES, TRAFFIC_SOURCE_CODES } from './options';

/**
 * 4.4 Campaign（F3）表单校验（UX 层镜像后端校验；后端仍是最终权威）：
 * - Campaign：name≤160、code ^[a-z0-9][a-z0-9_-]*$ ≤60、description≤2000、country ISO-2 ∈ offer.countries、
 *   language BCP-47、dailyBudget ≥0 ≤6 位小数 <1e12、budgetCurrency ISO-3、targetType∈6 枚举（NONE 时 targetValue 必须为空，否则必填）、
 *   startDate/endDate yyyy-MM-dd 且 end≥start、tags ≤20 且 ^[a-z0-9_-]{1,40}$（小写去重）、adGroupName≤160；
 * - TrackingLink：destinationUrl http(s) ≤2048，不得含 subid=/sub2id=/gclid/irclickid，host ∈ offer.landingUrl/trackingUrl 的 host；utm_* ≤200 且 ^[A-Za-z0-9._~-]*$；
 * - Placement：name≤160、placementType∈6 枚举、externalPlacementId≤255、country ISO-2；名字在 campaign 内唯一（409 DATA_CONFLICT 由后端判）；
 * - TrafficSourceAccount：externalAccountId（GOOGLE_ADS 去横杠后 4–33 位数字；其他 ^[A-Za-z0-9_-]{4,64}$）、name≤120、currency ISO-3、timezone IANA。
 */
const HTTP_URL = /^https?:\/\/.+/i;
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
const CODE = /^[a-z0-9][a-z0-9_-]*$/;
const TAG = /^[a-z0-9_-]{1,40}$/;
const LANG = /^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$/;
const CURRENCY = /^[A-Za-z]{3}$/;
const UTM = /^[A-Za-z0-9._~-]*$/;
const DECIMAL = /^\d+(\.\d{1,6})?$/;
const COUNTRY = /^[A-Za-z]{2}$/;
const MAX_AMOUNT = 1e12;

const optionalText = (max: number, label: string) =>
  z.string().trim().max(max, `${label} 最多 ${max} 个字符`);
const requiredText = (max: number, label: string) =>
  z.string().trim().min(1, `请输入${label}`).max(max, `${label} 最多 ${max} 个字符`);

const amountField = (label: string) =>
  z
    .string()
    .trim()
    .refine(
      (value) => value === '' || (DECIMAL.test(value) && Number(value) < MAX_AMOUNT),
      `${label} 需为非负数、最多 6 位小数且小于 1e12`,
    );
const dateField = (label: string) =>
  z
    .string()
    .trim()
    .refine((value) => value === '' || ISO_DATE.test(value), `${label} 需为 yyyy-MM-dd`);
const currencyField = (label: string) =>
  z
    .string()
    .trim()
    .refine((value) => value === '' || CURRENCY.test(value), `${label} 需为 ISO-4217（3 位字母）`);
const countryField = (message = 'Country 需为 ISO 3166-1 alpha-2（2 位字母）') =>
  z
    .string()
    .trim()
    .regex(COUNTRY, message)
    .transform((value) => value.toUpperCase());

/** "A, b  c，D" → ['a','b','c','d']（小写、去重、保序）。 */
export function parseTags(text: string): string[] {
  const seen = new Set<string>();
  text
    .split(/[\s,，]+/)
    .map((token) => token.trim().toLowerCase())
    .filter((token) => token.length > 0)
    .forEach((token) => seen.add(token));
  return [...seen];
}

const tagsField = z.string().superRefine((value, ctx) => {
  const tokens = parseTags(value);
  if (tokens.length > 20) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, message: 'Tags 最多 20 个' });
    return;
  }
  const invalid = tokens.find((token) => !TAG.test(token));
  if (invalid) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      message: `Tag "${invalid}" 无效（需匹配 ^[a-z0-9_-]{1,40}$）`,
    });
  }
});

export function campaignTagsText(tags: string[]): string {
  return tags.join(', ');
}

/* ---------------------------------------------------------------- Campaign create/update */

export const campaignCreateSchema = z
  .object({
    offerId: z.string().min(1, '请选择 Offer'),
    name: requiredText(160, 'Campaign 名称'),
    code: optionalText(60, 'Code').refine(
      (value) => value === '' || CODE.test(value),
      'Code 需匹配 ^[a-z0-9][a-z0-9_-]*$（≤60）',
    ),
    description: optionalText(2000, '描述'),
    country: countryField(),
    language: optionalText(10, '语言').refine(
      (value) => value === '' || LANG.test(value),
      '语言需为 BCP-47 代码（如 en、zh-CN）',
    ),
    dailyBudget: amountField('Daily Budget'),
    budgetCurrency: currencyField('预算币种'),
    targetType: z.enum(TARGET_TYPES),
    targetValue: amountField('Target Value'),
    startDate: dateField('开始日期'),
    endDate: dateField('结束日期'),
    tags: tagsField,
    adGroupName: optionalText(160, 'Ad Group 名称'),
    trafficSourceCode: z.enum(TRAFFIC_SOURCE_CODES),
  })
  .superRefine((value, ctx) => {
    if (value.targetType !== 'NONE' && value.targetValue.trim() === '') {
      ctx.addIssue({
        path: ['targetValue'],
        code: z.ZodIssueCode.custom,
        message: 'Target Type 不是 NONE 时 Target Value 必填',
      });
    }
    if (value.targetType === 'NONE' && value.targetValue.trim() !== '') {
      ctx.addIssue({
        path: ['targetValue'],
        code: z.ZodIssueCode.custom,
        message: 'Target Type 为 NONE 时 Target Value 必须留空',
      });
    }
    if (
      value.startDate.trim() !== '' &&
      value.endDate.trim() !== '' &&
      value.endDate.trim() < value.startDate.trim()
    ) {
      ctx.addIssue({
        path: ['endDate'],
        code: z.ZodIssueCode.custom,
        message: '结束日期不能早于开始日期',
      });
    }
  });

export type CampaignCreateValues = z.infer<typeof campaignCreateSchema>;

export const campaignCreateDefaults: CampaignCreateValues = {
  offerId: '',
  name: '',
  code: '',
  description: '',
  country: '',
  language: '',
  dailyBudget: '',
  budgetCurrency: '',
  targetType: 'NONE',
  targetValue: '',
  startDate: '',
  endDate: '',
  tags: '',
  adGroupName: '',
  trafficSourceCode: 'GOOGLE_ADS',
};

export function buildCreateCampaignBody(values: CampaignCreateValues): CreateCampaignBody {
  const tags = parseTags(values.tags);
  const currency = values.budgetCurrency.trim().toUpperCase();
  return {
    offerId: values.offerId,
    name: values.name.trim(),
    code: values.code.trim() || undefined,
    description: values.description.trim() || undefined,
    country: values.country.trim().toUpperCase(),
    language: values.language.trim() || undefined,
    dailyBudget: values.dailyBudget.trim() || undefined,
    budgetCurrency: currency || undefined,
    targetType: values.targetType,
    targetValue: values.targetType === 'NONE' ? undefined : values.targetValue.trim() || undefined,
    startDate: values.startDate.trim() || undefined,
    endDate: values.endDate.trim() || undefined,
    tags: tags.length > 0 ? tags : undefined,
    adGroupName: values.adGroupName.trim() || undefined,
    trafficSourceCode: values.trafficSourceCode,
  };
}

export const campaignUpdateSchema = z
  .object({
    name: requiredText(160, 'Campaign 名称'),
    description: optionalText(2000, '描述'),
    dailyBudget: amountField('Daily Budget'),
    budgetCurrency: currencyField('预算币种'),
    targetType: z.enum(TARGET_TYPES),
    targetValue: amountField('Target Value'),
    startDate: dateField('开始日期'),
    endDate: dateField('结束日期'),
    tags: tagsField,
  })
  .superRefine((value, ctx) => {
    if (value.targetType !== 'NONE' && value.targetValue.trim() === '') {
      ctx.addIssue({
        path: ['targetValue'],
        code: z.ZodIssueCode.custom,
        message: 'Target Type 不是 NONE 时 Target Value 必填',
      });
    }
    if (value.targetType === 'NONE' && value.targetValue.trim() !== '') {
      ctx.addIssue({
        path: ['targetValue'],
        code: z.ZodIssueCode.custom,
        message: 'Target Type 为 NONE 时 Target Value 必须留空',
      });
    }
    if (
      value.startDate.trim() !== '' &&
      value.endDate.trim() !== '' &&
      value.endDate.trim() < value.startDate.trim()
    ) {
      ctx.addIssue({
        path: ['endDate'],
        code: z.ZodIssueCode.custom,
        message: '结束日期不能早于开始日期',
      });
    }
  });

export type CampaignUpdateValues = z.infer<typeof campaignUpdateSchema>;

export function campaignUpdateDefaults(campaign: Campaign): CampaignUpdateValues {
  return {
    name: campaign.name,
    description: campaign.description ?? '',
    dailyBudget: campaign.dailyBudget == null ? '' : String(campaign.dailyBudget),
    budgetCurrency: campaign.budgetCurrency ?? '',
    targetType: (TARGET_TYPES as readonly string[]).includes(campaign.targetType)
      ? (campaign.targetType as CampaignUpdateValues['targetType'])
      : 'NONE',
    targetValue: campaign.targetValue == null ? '' : String(campaign.targetValue),
    startDate: campaign.startDate ?? '',
    endDate: campaign.endDate ?? '',
    tags: campaignTagsText(campaign.tags),
  };
}

/** 更新是部分更新：空串/空值字段省略（后端 null=不改）；description 空串 → 清空；tags 始终整包替换。 */
export function buildUpdateCampaignBody(values: CampaignUpdateValues): UpdateCampaignBody {
  const currency = values.budgetCurrency.trim().toUpperCase();
  return {
    name: values.name.trim(),
    description: values.description.trim(),
    dailyBudget: values.dailyBudget.trim() || undefined,
    budgetCurrency: currency || undefined,
    targetType: values.targetType,
    targetValue: values.targetType === 'NONE' ? undefined : values.targetValue.trim() || undefined,
    startDate: values.startDate.trim() || undefined,
    endDate: values.endDate.trim() || undefined,
    tags: parseTags(values.tags),
  };
}

/* ---------------------------------------------------------------- Tracking links */

export function destinationUrlError(value: string): string | null {
  const trimmed = value.trim();
  if (trimmed === '') return '请输入 Destination URL';
  if (trimmed.length > 2048) return 'Destination URL 最多 2048 个字符';
  if (!HTTP_URL.test(trimmed)) return 'Destination URL 必须为 http(s) 链接';
  const lower = trimmed.toLowerCase();
  if (
    lower.includes('subid=') ||
    lower.includes('sub2id=') ||
    lower.includes('gclid') ||
    lower.includes('irclickid')
  ) {
    return 'Destination URL 不得包含 subid/sub2id/gclid/irclickid（这些由 tracking template 追加）';
  }
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      return 'Destination URL 必须为 http(s) 链接';
    }
  } catch {
    return 'Destination URL 不是合法 URL';
  }
  return null;
}

/** host 必须 ∈ offer.landingUrl / offer.trackingUrl 的 host（与后端 validateDestination 同规则）。 */
export function hostAllowed(
  destinationUrl: string,
  offer: Pick<OfferSummary, 'landingUrl' | 'trackingUrl'> | null | undefined,
): boolean {
  if (!offer) return false;
  const allowed = new Set<string>();
  [offer.landingUrl, offer.trackingUrl].forEach((url) => {
    if (!url) return;
    try {
      const host = new URL(url).hostname.toLowerCase();
      if (host) allowed.add(host);
    } catch {
      // 后端存的 offer URL 非法 → 不算允许的 host
    }
  });
  try {
    const host = new URL(destinationUrl.trim()).hostname.toLowerCase();
    return allowed.has(host);
  } catch {
    return false;
  }
}

const utmField = (label: string) =>
  z
    .string()
    .trim()
    .max(200, `${label} 最多 200 个字符`)
    .refine(
      (value) => value === '' || UTM.test(value),
      `${label} 仅允许 A-Z a-z 0-9 . _ ~ -（≤200）`,
    );

const destinationUrlField = z
  .string()
  .trim()
  .superRefine((value, ctx) => {
    const error = destinationUrlError(value);
    if (error) ctx.addIssue({ code: z.ZodIssueCode.custom, message: error });
  });

const utmShape = {
  utmSource: utmField('utm_source'),
  utmMedium: utmField('utm_medium'),
  utmCampaign: utmField('utm_campaign'),
  utmContent: utmField('utm_content'),
  utmTerm: utmField('utm_term'),
};

export const trackingLinkCreateSchema = z.object({
  destinationUrl: destinationUrlField,
  ...utmShape,
  placementId: z.string(),
  trafficSourceId: z.string(),
});

export type TrackingLinkCreateValues = z.infer<typeof trackingLinkCreateSchema>;

export const trackingLinkCreateDefaults: TrackingLinkCreateValues = {
  destinationUrl: '',
  utmSource: '',
  utmMedium: '',
  utmCampaign: '',
  utmContent: '',
  utmTerm: '',
  placementId: '',
  trafficSourceId: '',
};

export function buildTrackingLinkCreateBody(
  values: TrackingLinkCreateValues,
): CreateTrackingLinkBody {
  return {
    destinationUrl: values.destinationUrl.trim(),
    placementId: values.placementId || undefined,
    trafficSourceId: values.trafficSourceId || undefined,
    utmSource: values.utmSource.trim() || undefined,
    utmMedium: values.utmMedium.trim() || undefined,
    utmCampaign: values.utmCampaign.trim() || undefined,
    utmContent: values.utmContent.trim() || undefined,
    utmTerm: values.utmTerm.trim() || undefined,
  };
}

export const trackingLinkUpdateSchema = z.object({
  destinationUrl: destinationUrlField,
  ...utmShape,
});

export type TrackingLinkUpdateValues = z.infer<typeof trackingLinkUpdateSchema>;

export function trackingLinkDefaults(link: TrackingLink): TrackingLinkUpdateValues {
  return {
    destinationUrl: link.destinationUrl,
    utmSource: link.utmSource ?? '',
    utmMedium: link.utmMedium ?? '',
    utmCampaign: link.utmCampaign ?? '',
    utmContent: link.utmContent ?? '',
    utmTerm: link.utmTerm ?? '',
  };
}

/** 更新：url/utm 空串 = 清空（后端 normalizeUtm('') → null）；status 只由状态动作发送。 */
export function buildTrackingLinkUpdateBody(
  values: TrackingLinkUpdateValues,
): UpdateTrackingLinkBody {
  return {
    destinationUrl: values.destinationUrl.trim(),
    utmSource: values.utmSource.trim(),
    utmMedium: values.utmMedium.trim(),
    utmCampaign: values.utmCampaign.trim(),
    utmContent: values.utmContent.trim(),
    utmTerm: values.utmTerm.trim(),
  };
}

/* ---------------------------------------------------------------- Placements */

export const placementCreateSchema = z.object({
  sourceId: z.string().min(1, '请选择流量源'),
  name: requiredText(160, 'Placement 名称'),
  placementType: z.enum(PLACEMENT_TYPES),
  externalPlacementId: optionalText(255, '外部 Placement ID'),
  country: z
    .string()
    .trim()
    .refine(
      (value) => value === '' || COUNTRY.test(value),
      'Country 需为 ISO 3166-1 alpha-2（2 位字母）',
    )
    .transform((value) => value.toUpperCase()),
});

export type PlacementCreateValues = z.infer<typeof placementCreateSchema>;

export const placementCreateDefaults: PlacementCreateValues = {
  sourceId: '',
  name: '',
  placementType: 'SEARCH',
  externalPlacementId: '',
  country: '',
};

export function buildPlacementCreateBody(values: PlacementCreateValues): CreatePlacementBody {
  return {
    sourceId: values.sourceId,
    name: values.name.trim(),
    placementType: values.placementType,
    externalPlacementId: values.externalPlacementId.trim() || undefined,
    country: values.country.trim().toUpperCase() || undefined,
  };
}

export const placementUpdateSchema = z.object({
  name: requiredText(160, 'Placement 名称'),
  externalPlacementId: optionalText(255, '外部 Placement ID'),
  country: z
    .string()
    .trim()
    .refine(
      (value) => value === '' || COUNTRY.test(value),
      'Country 需为 ISO 3166-1 alpha-2（2 位字母）',
    )
    .transform((value) => value.toUpperCase()),
});

export type PlacementUpdateValues = z.infer<typeof placementUpdateSchema>;

export function placementDefaults(placement: Placement): PlacementUpdateValues {
  return {
    name: placement.name,
    externalPlacementId: placement.externalPlacementId ?? '',
    country: placement.country ?? '',
  };
}

/** 更新：externalPlacementId/country 空串 → 后端归一为 null（清空）。 */
export function buildPlacementUpdateBody(values: PlacementUpdateValues): UpdatePlacementBody {
  return {
    name: values.name.trim(),
    externalPlacementId: values.externalPlacementId.trim(),
    country: values.country.trim().toUpperCase(),
  };
}

/* ---------------------------------------------------------------- Traffic source accounts */

export function isValidTimeZone(value: string): boolean {
  try {
    Intl.DateTimeFormat(undefined, { timeZone: value });
    return true;
  } catch {
    return false;
  }
}

export const trafficSourceAccountSchema = z
  .object({
    trafficSourceCode: z.enum(TRAFFIC_SOURCE_CODES),
    externalAccountId: z.string().trim().min(1, '请输入外部账号 ID'),
    name: requiredText(120, '账号名称'),
    currency: z.string().trim().regex(CURRENCY, '币种需为 ISO-4217（3 位字母）'),
    timezone: z.string().trim().min(1, '请输入时区（IANA）'),
  })
  .superRefine((value, ctx) => {
    if (value.trafficSourceCode === 'GOOGLE_ADS') {
      const normalized = value.externalAccountId.replace(/-/g, '').trim();
      if (!/^[0-9]{4,33}$/.test(normalized)) {
        ctx.addIssue({
          path: ['externalAccountId'],
          code: z.ZodIssueCode.custom,
          message: 'Google Ads customer id 需为 4–33 位数字（可含横杠，提交时去横杠）',
        });
      }
    } else if (!/^[A-Za-z0-9_-]{4,64}$/.test(value.externalAccountId)) {
      ctx.addIssue({
        path: ['externalAccountId'],
        code: z.ZodIssueCode.custom,
        message: '外部账号 ID 需为 4–64 位 A-Z a-z 0-9 _ -',
      });
    }
    if (!isValidTimeZone(value.timezone)) {
      ctx.addIssue({
        path: ['timezone'],
        code: z.ZodIssueCode.custom,
        message: '时区需为合法的 IANA 时区（如 Asia/Shanghai、America/New_York）',
      });
    }
  });

export type TrafficSourceAccountValues = z.infer<typeof trafficSourceAccountSchema>;

export const trafficSourceAccountDefaults: TrafficSourceAccountValues = {
  trafficSourceCode: 'GOOGLE_ADS',
  externalAccountId: '',
  name: '',
  currency: '',
  timezone: '',
};

export function buildTrafficSourceAccountBody(
  values: TrafficSourceAccountValues,
): CreateTrafficSourceAccountBody {
  const external =
    values.trafficSourceCode === 'GOOGLE_ADS'
      ? values.externalAccountId.replace(/-/g, '').trim()
      : values.externalAccountId.trim();
  return {
    trafficSourceCode: values.trafficSourceCode,
    externalAccountId: external,
    name: values.name.trim(),
    currency: values.currency.trim().toUpperCase(),
    timezone: values.timezone.trim(),
  };
}
