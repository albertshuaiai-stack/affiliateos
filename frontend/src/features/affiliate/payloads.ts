import { getCurrentLocale, tFor } from '@/i18n';
import type { CommissionRule, CommissionRuleTier, UpsertCommissionRuleBody } from '@/api/affiliate';
import type { CommissionRuleValues } from './schemas';

/** 佣金规则表单 → PUT/POST 载荷（字符串原样提交；后端 BigDecimal 解析；TIERED 不带 rate）。 */
export function buildRulePayload(values: CommissionRuleValues): UpsertCommissionRuleBody {
  const payload: UpsertCommissionRuleBody = {
    ruleType: values.ruleType,
    currency: values.currency.trim().toUpperCase(),
    effectiveFrom: values.effectiveFrom,
    effectiveTo: values.effectiveTo.trim() || null,
  };
  if (values.ruleType === 'TIERED_PERCENTAGE') {
    payload.tiers = values.tiers.map((tier, index) => ({
      tierOrder: index,
      fromAmount: tier.fromAmount.trim(),
      toAmount: tier.toAmount.trim() || null,
      rate: tier.rate.trim(),
    }));
  } else {
    payload.rate = values.rate.trim();
  }
  return payload;
}

/** 既有规则 → 表单默认值（编辑用）。 */
export function toRuleFormValues(rule: CommissionRule): CommissionRuleValues {
  return {
    ruleType: rule.ruleType as CommissionRuleValues['ruleType'],
    rate: rule.rate == null ? '' : String(rule.rate),
    currency: rule.currency,
    effectiveFrom: rule.effectiveFrom,
    effectiveTo: rule.effectiveTo ?? '',
    tiers: rule.tiers.map((tier) => ({
      fromAmount: String(tier.fromAmount),
      toAmount: tier.toAmount == null ? '' : String(tier.toAmount),
      rate: String(tier.rate),
    })),
  };
}

/** 阶梯摘要展示（不改金额；只做字符串拼接）。 */
export function formatTiers(tiers: CommissionRuleTier[]): string {
  if (tiers.length === 0) return '—';
  return [...tiers]
    .sort((left, right) => left.tierOrder - right.tierOrder)
    .map((tier) => {
      const upper = tier.toAmount == null ? '+' : `–${String(tier.toAmount)}`;
      return `${String(tier.fromAmount)}${upper}：${String(tier.rate)}%`;
    })
    .join('；');
}

/** 规则费率展示：阶梯 → 档数 + 摘要；百分比/固定金额 → rate + 单位。 */
export function formatRuleRate(
  rule: Pick<CommissionRule, 'ruleType' | 'rate' | 'currency' | 'tiers'>,
): string {
  if (rule.ruleType === 'TIERED_PERCENTAGE') {
    return tFor(getCurrentLocale(), 'affiliate.rule.tiersCount', {
      n: rule.tiers.length,
      tiers: formatTiers(rule.tiers),
    });
  }
  const rate = rule.rate == null ? '—' : String(rule.rate);
  return rule.ruleType === 'PERCENTAGE' ? `${rate}%` : `${rate} ${rule.currency}`;
}
