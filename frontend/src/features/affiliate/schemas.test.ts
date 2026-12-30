import { describe, expect, it } from 'vitest';
import type { CommissionRule } from '@/api/affiliate';
import { buildCredentialsPayload } from './credentials';
import { buildRulePayload, formatRuleRate, formatTiers, toRuleFormValues } from './payloads';
import {
  commissionRuleSchema,
  networkAccountCreateSchema,
  offerCreateSchema,
  parseCountryTokens,
  programCreateSchema,
} from './schemas';

const offerBase = {
  programId: 'prog-1',
  name: 'Offer A',
  externalOfferId: '',
  description: '',
  landingUrl: 'https://example.com/landing',
  trackingUrl: 'https://example.com/track?aff=1',
  termsUrl: '',
  countries: 'us, gb',
  category: '',
  currency: 'usd',
};

describe('4.3 表单 schema', () => {
  it('countries 解析：大写去重（逗号/空格分隔）', () => {
    expect(parseCountryTokens('us, gb，DE  us')).toEqual(['US', 'GB', 'DE']);
    expect(parseCountryTokens('   ')).toEqual([]);
  });

  it('Offer：URL 必须 http(s)；Landing/Tracking 不得含固定点击标识；Tracking 不得含 subid/sub2id；国家/币种格式', () => {
    expect(offerCreateSchema.safeParse(offerBase).success).toBe(true);
    expect(offerCreateSchema.safeParse({ ...offerBase, landingUrl: 'ftp://x' }).success).toBe(
      false,
    );
    expect(
      offerCreateSchema.safeParse({ ...offerBase, landingUrl: 'https://x.com/?gclid=123' }).success,
    ).toBe(false);
    expect(
      offerCreateSchema.safeParse({ ...offerBase, trackingUrl: 'https://x.com/t?subid={subid}' })
        .success,
    ).toBe(false);
    expect(
      offerCreateSchema.safeParse({ ...offerBase, trackingUrl: 'https://x.com/t?sub2id=abc' })
        .success,
    ).toBe(false);
    expect(offerCreateSchema.safeParse({ ...offerBase, countries: 'USA' }).success).toBe(false);
    expect(offerCreateSchema.safeParse({ ...offerBase, currency: 'US' }).success).toBe(false);
    expect(offerCreateSchema.safeParse({ ...offerBase, programId: '' }).success).toBe(false);
  });

  it('Program / 网络账号：必填与长度 / URL', () => {
    const program = {
      networkAccountId: 'acc-1',
      name: 'P',
      externalProgramId: '',
      advertiserName: '',
      programUrl: '',
    };
    expect(programCreateSchema.safeParse(program).success).toBe(true);
    expect(programCreateSchema.safeParse({ ...program, networkAccountId: '' }).success).toBe(false);
    expect(programCreateSchema.safeParse({ ...program, programUrl: 'ftp://x' }).success).toBe(
      false,
    );
    expect(
      networkAccountCreateSchema.safeParse({
        networkId: 'net-1',
        label: 'A',
        externalAccountId: '',
      }).success,
    ).toBe(true);
    expect(
      networkAccountCreateSchema.safeParse({ networkId: '', label: 'A', externalAccountId: '' })
        .success,
    ).toBe(false);
  });

  it('佣金规则：百分比/固定金额范围；日期顺序；币种', () => {
    const rule = {
      ruleType: 'PERCENTAGE',
      rate: '12.5',
      currency: 'usd',
      effectiveFrom: '2026-01-01',
      effectiveTo: '',
      tiers: [],
    };
    expect(commissionRuleSchema.safeParse(rule).success).toBe(true);
    expect(commissionRuleSchema.safeParse({ ...rule, rate: '100.01' }).success).toBe(false);
    expect(commissionRuleSchema.safeParse({ ...rule, rate: '0' }).success).toBe(false);
    expect(commissionRuleSchema.safeParse({ ...rule, rate: '1.1234567' }).success).toBe(false);
    expect(commissionRuleSchema.safeParse({ ...rule, currency: 'US' }).success).toBe(false);
    expect(commissionRuleSchema.safeParse({ ...rule, effectiveTo: '2025-12-31' }).success).toBe(
      false,
    );
    expect(
      commissionRuleSchema.safeParse({ ...rule, ruleType: 'FIXED_AMOUNT', rate: '0.5' }).success,
    ).toBe(true);
    expect(
      commissionRuleSchema.safeParse({ ...rule, ruleType: 'FIXED_AMOUNT', rate: '1000' }).success,
    ).toBe(false);
  });

  it('佣金规则 TIERED：至少 1 档、不带 rate、档位连续且仅最后一档可空 toAmount、档位费率 (0,100]', () => {
    const base = {
      ruleType: 'TIERED_PERCENTAGE',
      rate: '',
      currency: 'USD',
      effectiveFrom: '2026-01-01',
      effectiveTo: '',
      tiers: [
        { fromAmount: '0', toAmount: '100', rate: '5' },
        { fromAmount: '100', toAmount: '', rate: '8' },
      ],
    };
    expect(commissionRuleSchema.safeParse(base).success).toBe(true);
    expect(commissionRuleSchema.safeParse({ ...base, tiers: [] }).success).toBe(false);
    expect(commissionRuleSchema.safeParse({ ...base, rate: '5' }).success).toBe(false);
    expect(
      commissionRuleSchema.safeParse({
        ...base,
        tiers: [
          { fromAmount: '0', toAmount: '100', rate: '5' },
          { fromAmount: '150', toAmount: '', rate: '8' },
        ],
      }).success,
    ).toBe(false);
    expect(
      commissionRuleSchema.safeParse({
        ...base,
        tiers: [
          { fromAmount: '0', toAmount: '', rate: '5' },
          { fromAmount: '100', toAmount: '', rate: '8' },
        ],
      }).success,
    ).toBe(false);
    expect(
      commissionRuleSchema.safeParse({
        ...base,
        tiers: [{ fromAmount: '0', toAmount: '100', rate: '101' }],
      }).success,
    ).toBe(false);
    // 非最后一档不能留空 toAmount
    expect(
      commissionRuleSchema.safeParse({
        ...base,
        tiers: [
          { fromAmount: '0', toAmount: '', rate: '5' },
          { fromAmount: '100', toAmount: '', rate: '8' },
        ],
      }).success,
    ).toBe(false);
    // toAmount 必须 > fromAmount
    expect(
      commissionRuleSchema.safeParse({
        ...base,
        tiers: [{ fromAmount: '10', toAmount: '5', rate: '5' }],
      }).success,
    ).toBe(false);
    // 非阶梯规则不得带阶梯
    expect(
      commissionRuleSchema.safeParse({
        ...base,
        ruleType: 'PERCENTAGE',
        rate: '5',
        tiers: [{ fromAmount: '0', toAmount: '100', rate: '5' }],
      }).success,
    ).toBe(false);
  });

  it('凭证载荷：忽略空行；空键/空值/重复键/全空 → 报错', () => {
    expect(
      buildCredentialsPayload([
        { key: 'apiKey', value: 's1' },
        { key: '', value: '' },
      ]),
    ).toEqual({ ok: true, payload: { apiKey: 's1' } });
    expect(buildCredentialsPayload([{ key: '', value: '' }]).ok).toBe(false);
    expect(
      buildCredentialsPayload([
        { key: 'a', value: '1' },
        { key: 'a', value: '2' },
      ]).ok,
    ).toBe(false);
    expect(buildCredentialsPayload([{ key: 'a', value: '' }]).ok).toBe(false);
    expect(buildCredentialsPayload([{ key: '', value: 'x' }]).ok).toBe(false);
  });
});

describe('佣金规则载荷与展示', () => {
  it('buildRulePayload：TIERED 不带 rate、tierOrder 自动 0..n、空 toAmount → null、币种大写', () => {
    const payload = buildRulePayload({
      ruleType: 'TIERED_PERCENTAGE',
      rate: '',
      currency: ' usd ',
      effectiveFrom: '2026-01-01',
      effectiveTo: '',
      tiers: [
        { fromAmount: '0', toAmount: '100', rate: '5' },
        { fromAmount: '100', toAmount: '', rate: '8' },
      ],
    });
    expect(payload).toEqual({
      ruleType: 'TIERED_PERCENTAGE',
      currency: 'USD',
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      tiers: [
        { tierOrder: 0, fromAmount: '0', toAmount: '100', rate: '5' },
        { tierOrder: 1, fromAmount: '100', toAmount: null, rate: '8' },
      ],
    });
    expect(payload.rate).toBeUndefined();
    const percentage = buildRulePayload({
      ruleType: 'PERCENTAGE',
      rate: '12.5',
      currency: 'usd',
      effectiveFrom: '2026-01-01',
      effectiveTo: '2026-02-01',
      tiers: [],
    });
    expect(percentage).toEqual({
      ruleType: 'PERCENTAGE',
      rate: '12.5',
      currency: 'USD',
      effectiveFrom: '2026-01-01',
      effectiveTo: '2026-02-01',
    });
  });

  it('formatTiers / formatRuleRate / toRuleFormValues', () => {
    expect(
      formatTiers([
        { tierOrder: 1, fromAmount: 100, toAmount: null, rate: 8 },
        { tierOrder: 0, fromAmount: 0, toAmount: 100, rate: 5 },
      ]),
    ).toBe('0–100：5%；100+：8%');
    expect(formatRuleRate({ ruleType: 'PERCENTAGE', rate: 12.5, currency: 'USD', tiers: [] })).toBe(
      '12.5%',
    );
    expect(
      formatRuleRate({ ruleType: 'FIXED_AMOUNT', rate: '25', currency: 'USD', tiers: [] }),
    ).toBe('25 USD');
    const rule: CommissionRule = {
      id: 'rule-2',
      offerId: 'offer-1',
      ruleType: 'TIERED_PERCENTAGE',
      rate: null,
      currency: 'USD',
      effectiveFrom: '2026-02-01',
      effectiveTo: '2026-03-01',
      status: 'ACTIVE',
      version: 1,
      source: 'MANUAL',
      externalRuleId: null,
      tiers: [
        { tierOrder: 0, fromAmount: 0, toAmount: 100, rate: 5 },
        { tierOrder: 1, fromAmount: 100, toAmount: null, rate: 8 },
      ],
      createdAt: '2026-12-30T08:00:00Z',
      updatedAt: '2026-12-30T08:00:00Z',
    };
    expect(toRuleFormValues(rule)).toEqual({
      ruleType: 'TIERED_PERCENTAGE',
      rate: '',
      currency: 'USD',
      effectiveFrom: '2026-02-01',
      effectiveTo: '2026-03-01',
      tiers: [
        { fromAmount: '0', toAmount: '100', rate: '5' },
        { fromAmount: '100', toAmount: '', rate: '8' },
      ],
    });
  });
});
