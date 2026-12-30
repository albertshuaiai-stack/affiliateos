import { describe, expect, it } from 'vitest';
import {
  buildCreateCampaignBody,
  buildPlacementUpdateBody,
  buildTrackingLinkCreateBody,
  buildTrafficSourceAccountBody,
  buildUpdateCampaignBody,
  campaignCreateDefaults,
  campaignCreateSchema,
  campaignTagsText,
  campaignUpdateSchema,
  destinationUrlError,
  hostAllowed,
  isValidTimeZone,
  parseTags,
  placementCreateSchema,
  trackingLinkCreateSchema,
  trafficSourceAccountSchema,
} from './schemas';

describe('4.4 Campaign 表单 schema', () => {
  const base = {
    ...campaignCreateDefaults,
    offerId: 'offer-1',
    name: 'My Campaign',
    country: 'us',
  };

  it('campaignCreate：必填 / 枚举 / 国家大写 / code 格式', () => {
    const parsed = campaignCreateSchema.safeParse(base);
    expect(parsed.success).toBe(true);
    if (parsed.success) expect(parsed.data.country).toBe('US');
    expect(campaignCreateSchema.safeParse({ ...base, name: '' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, offerId: '' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, country: 'USA' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, code: 'Bad Code' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, code: 'my_code-1' }).success).toBe(true);
  });

  it('targetType / targetValue 联动', () => {
    expect(campaignCreateSchema.safeParse({ ...base, targetType: 'CPA' }).success).toBe(false);
    expect(
      campaignCreateSchema.safeParse({ ...base, targetType: 'CPA', targetValue: '12.5' }).success,
    ).toBe(true);
    expect(
      campaignCreateSchema.safeParse({ ...base, targetType: 'NONE', targetValue: '1' }).success,
    ).toBe(false);
  });

  it('日期顺序 / 金额 / 币种 / 语言 / tags / adGroupName', () => {
    expect(
      campaignCreateSchema.safeParse({ ...base, startDate: '2026-02-01', endDate: '2026-01-01' })
        .success,
    ).toBe(false);
    expect(
      campaignCreateSchema.safeParse({ ...base, startDate: '2026-01-01', endDate: '2026-01-01' })
        .success,
    ).toBe(true);
    expect(campaignCreateSchema.safeParse({ ...base, dailyBudget: '1.1234567' }).success).toBe(
      false,
    );
    expect(campaignCreateSchema.safeParse({ ...base, dailyBudget: '-1' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, dailyBudget: '50.25' }).success).toBe(true);
    expect(campaignCreateSchema.safeParse({ ...base, budgetCurrency: 'US' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, language: 'zh-CN' }).success).toBe(true);
    expect(campaignCreateSchema.safeParse({ ...base, language: 'zh_CN' }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, tags: 'A, b c' }).success).toBe(true);
    expect(campaignCreateSchema.safeParse({ ...base, tags: 'bad tag!' }).success).toBe(false);
    const tooMany = Array.from({ length: 21 }, (_, index) => `t${index}`).join(',');
    expect(campaignCreateSchema.safeParse({ ...base, tags: tooMany }).success).toBe(false);
    expect(campaignCreateSchema.safeParse({ ...base, adGroupName: 'x'.repeat(161) }).success).toBe(
      false,
    );
  });

  it('parseTags / campaignTagsText / buildCreateCampaignBody', () => {
    expect(parseTags('Q1, us  q1，de')).toEqual(['q1', 'us', 'de']);
    expect(campaignTagsText(['q1', 'us'])).toBe('q1, us');
    const body = buildCreateCampaignBody({
      ...base,
      code: '',
      description: '  d  ',
      language: '',
      dailyBudget: ' 50 ',
      budgetCurrency: 'usd',
      targetType: 'NONE',
      targetValue: '',
      startDate: '2026-01-01',
      endDate: '',
      tags: 'Q1, us',
      adGroupName: ' Main2 ',
    });
    expect(body).toMatchObject({
      offerId: 'offer-1',
      name: 'My Campaign',
      country: 'US',
      description: 'd',
      dailyBudget: '50',
      budgetCurrency: 'USD',
      targetType: 'NONE',
      startDate: '2026-01-01',
      tags: ['q1', 'us'],
      adGroupName: 'Main2',
      trafficSourceCode: 'GOOGLE_ADS',
    });
    expect(body.code).toBeUndefined();
    expect(body.endDate).toBeUndefined();
    expect(body.language).toBeUndefined();
    expect(body.targetValue).toBeUndefined();
  });

  it('campaignUpdate / buildUpdateCampaignBody：tags 整包、description 空串清空、空预算省略', () => {
    const values = {
      name: 'N',
      description: '',
      dailyBudget: '',
      budgetCurrency: '',
      targetType: 'NONE' as const,
      targetValue: '',
      startDate: '',
      endDate: '',
      tags: '',
    };
    expect(campaignUpdateSchema.safeParse(values).success).toBe(true);
    expect(buildUpdateCampaignBody(values)).toEqual({
      name: 'N',
      description: '',
      targetType: 'NONE',
      targetValue: undefined,
      tags: [],
    });
    expect(
      campaignUpdateSchema.safeParse({ ...values, targetType: 'ROAS', targetValue: '2.5' }).success,
    ).toBe(true);
    expect(
      campaignUpdateSchema.safeParse({ ...values, targetType: 'ROAS', targetValue: '' }).success,
    ).toBe(false);
  });
});

describe('4.4 TrackingLink / Placement / TrafficSourceAccount schema', () => {
  it('destinationUrl 规则与 host 校验', () => {
    expect(destinationUrlError('ftp://x')).toContain('http(s)');
    expect(destinationUrlError('not a url')).toContain('http(s)');
    expect(destinationUrlError('https://bonusarrive.com/us?subid=1')).toContain('subid');
    expect(destinationUrlError('https://bonusarrive.com/us?sub2id=1')).toContain('subid');
    expect(destinationUrlError('https://bonusarrive.com/us?gclid=abc')).toContain('subid');
    expect(destinationUrlError('https://bonusarrive.com/us?irclickid=abc')).toContain('subid');
    expect(destinationUrlError('https://bonusarrive.com/us')).toBeNull();
    const offer = {
      landingUrl: 'https://bonusarrive.com/us',
      trackingUrl: 'https://bonusarrive.com/track?aff=1',
    };
    expect(hostAllowed('https://bonusarrive.com/foo', offer)).toBe(true);
    expect(hostAllowed('https://evil.com/foo', offer)).toBe(false);
    expect(hostAllowed('https://bonusarrive.com/foo', null)).toBe(false);
  });

  it('trackingLinkCreateSchema / buildTrackingLinkCreateBody', () => {
    const base = {
      destinationUrl: 'https://bonusarrive.com/us',
      utmSource: 'google',
      utmMedium: '',
      utmCampaign: '',
      utmContent: '',
      utmTerm: '',
      placementId: '',
      trafficSourceId: '',
    };
    expect(trackingLinkCreateSchema.safeParse(base).success).toBe(true);
    expect(trackingLinkCreateSchema.safeParse({ ...base, utmSource: 'bad source!' }).success).toBe(
      false,
    );
    expect(
      trackingLinkCreateSchema.safeParse({ ...base, destinationUrl: 'https://x.com/a' }).success,
    ).toBe(true);
    expect(buildTrackingLinkCreateBody({ ...base, utmSource: ' google ', utmMedium: '' })).toEqual({
      destinationUrl: 'https://bonusarrive.com/us',
      placementId: undefined,
      trafficSourceId: undefined,
      utmSource: 'google',
      utmMedium: undefined,
      utmCampaign: undefined,
      utmContent: undefined,
      utmTerm: undefined,
    });
  });

  it('placement schema / buildPlacementUpdateBody', () => {
    expect(
      placementCreateSchema.safeParse({
        sourceId: 'ts-1',
        name: 'P',
        placementType: 'SEARCH',
        externalPlacementId: '',
        country: 'us',
      }).success,
    ).toBe(true);
    expect(
      placementCreateSchema.safeParse({
        sourceId: '',
        name: 'P',
        placementType: 'SEARCH',
        externalPlacementId: '',
        country: '',
      }).success,
    ).toBe(false);
    expect(
      placementCreateSchema.safeParse({
        sourceId: 'ts-1',
        name: '',
        placementType: 'SEARCH',
        externalPlacementId: '',
        country: '',
      }).success,
    ).toBe(false);
    expect(
      placementCreateSchema.safeParse({
        sourceId: 'ts-1',
        name: 'P',
        placementType: 'X',
        externalPlacementId: '',
        country: '',
      }).success,
    ).toBe(false);
    expect(buildPlacementUpdateBody({ name: 'P', externalPlacementId: '', country: 'ca' })).toEqual(
      {
        name: 'P',
        externalPlacementId: '',
        country: 'CA',
      },
    );
  });

  it('trafficSourceAccount schema：Google Ads ID 去横杠 / 时区 / 币种', () => {
    const base = {
      trafficSourceCode: 'GOOGLE_ADS' as const,
      externalAccountId: '123-456-7890',
      name: 'A',
      currency: 'usd',
      timezone: 'Asia/Shanghai',
    };
    expect(trafficSourceAccountSchema.safeParse(base).success).toBe(true);
    expect(
      trafficSourceAccountSchema.safeParse({ ...base, externalAccountId: '123' }).success,
    ).toBe(false);
    expect(
      trafficSourceAccountSchema.safeParse({ ...base, externalAccountId: 'abc-def' }).success,
    ).toBe(false);
    expect(trafficSourceAccountSchema.safeParse({ ...base, timezone: 'Mars/Phobos' }).success).toBe(
      false,
    );
    expect(trafficSourceAccountSchema.safeParse({ ...base, currency: 'US' }).success).toBe(false);
    expect(
      trafficSourceAccountSchema.safeParse({
        ...base,
        trafficSourceCode: 'META',
        externalAccountId: 'meta_12345',
      }).success,
    ).toBe(true);
    expect(buildTrafficSourceAccountBody(base)).toEqual({
      trafficSourceCode: 'GOOGLE_ADS',
      externalAccountId: '1234567890',
      name: 'A',
      currency: 'USD',
      timezone: 'Asia/Shanghai',
    });
    expect(isValidTimeZone('UTC')).toBe(true);
    expect(isValidTimeZone('Not/AZone')).toBe(false);
  });
});
