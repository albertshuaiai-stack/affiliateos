import { http, HttpResponse } from 'msw';
import type {
  AttributionView,
  ConversionView,
  ReconciliationRecordView,
  StatusHistoryView,
} from '@/api/tracking';
import { affiliateStore } from './affiliate-handlers';
import { API_BASE } from './base';

/**
 * 4.6 Tracking（F4）契约测试 fixtures + handlers（形状对齐后端 tracking/web as-built）：
 * - 角色 fixture：ws-1 = OWNER（tracking:read/manage）；ws-2 = MEMBER（无 tracking:read → 读也 403）；
 * - 转化：5 条（PENDING/MATCHED/CLICK、APPROVED/MATCHED/AD、PENDING/UNMATCHED/NONE、测试数据、REJECTED/CAMPAIGN）；
 *   列表 Spring Data 形状；详情含 currentAttribution（UNMATCHED 为 null）+ statusHistory；
 *   rematch 返回计数（不修改 fixture 状态）；
 * - 对账：3 条日记录（含 FLAGGED/PARTIAL 一条）；dateFrom/dateTo 必填；
 * - Webhook 令牌：创建/轮换递增版本（token 只在响应出现）；吊销 204；
 * 仅测试环境使用。
 */
const CONVERSIONS: ConversionView[] = [
  {
    id: 'cv-1',
    workspaceId: 'ws-1',
    networkAccountId: 'acc-1',
    externalConversionId: 'EXT-1001',
    externalOrderId: 'ORD-1001',
    status: 'PENDING',
    matchStatus: 'MATCHED',
    attributionLevel: 'CLICK',
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: 'GA-AG-1',
    externalAdId: 'GA-AD-1',
    externalClickId: 'gclid-abc',
    campaignId: 'camp-2',
    adgroupId: 'ag-2',
    offerId: 'offer-1',
    campaignLocalDate: '2026-12-29',
    amount: '59.99',
    amountCurrency: 'USD',
    commissionAmount: '6.00',
    commissionCurrency: 'USD',
    conversionTime: '2026-12-29T15:01:00Z',
    receivedAt: '2026-12-29T15:02:00Z',
    lastEventAt: '2026-12-29T15:02:00Z',
    isTest: false,
    attributionVersion: 1,
    attributionModelVersion: 'v2',
    attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
    attributionWindow: '30d',
    firstWebhookEventId: 'evt-1',
    lastWebhookEventId: 'evt-2',
    createdAt: '2026-12-29T15:02:00Z',
    updatedAt: '2026-12-29T15:02:00Z',
  },
  {
    id: 'cv-2',
    workspaceId: 'ws-1',
    networkAccountId: 'acc-1',
    externalConversionId: 'EXT-1002',
    externalOrderId: 'ORD-1002',
    status: 'APPROVED',
    matchStatus: 'MATCHED',
    attributionLevel: 'AD',
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: 'GA-AG-1',
    externalAdId: 'GA-AD-1',
    externalClickId: 'gclid-def',
    campaignId: 'camp-2',
    adgroupId: 'ag-2',
    offerId: 'offer-1',
    campaignLocalDate: '2026-12-28',
    amount: '120.00',
    amountCurrency: 'USD',
    commissionAmount: '12.00',
    commissionCurrency: 'USD',
    conversionTime: '2026-12-28T11:30:00Z',
    receivedAt: '2026-12-28T11:31:00Z',
    lastEventAt: '2026-12-29T09:00:00Z',
    isTest: false,
    attributionVersion: 2,
    attributionModelVersion: 'v2',
    attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
    attributionWindow: '30d',
    firstWebhookEventId: 'evt-3',
    lastWebhookEventId: 'evt-4',
    createdAt: '2026-12-28T11:31:00Z',
    updatedAt: '2026-12-29T09:00:00Z',
  },
  {
    id: 'cv-3',
    workspaceId: 'ws-1',
    networkAccountId: 'acc-2',
    externalConversionId: 'EXT-1003',
    externalOrderId: null,
    status: 'PENDING',
    matchStatus: 'UNMATCHED',
    attributionLevel: 'NONE',
    trafficSource: 'YEAHPROMOS',
    externalAccountId: 'yeah-main',
    externalCampaignId: null,
    externalAdgroupId: null,
    externalAdId: null,
    externalClickId: null,
    campaignId: null,
    adgroupId: null,
    offerId: null,
    campaignLocalDate: '2026-12-27',
    amount: '35.00',
    amountCurrency: 'USD',
    commissionAmount: null,
    commissionCurrency: null,
    conversionTime: '2026-12-27T08:15:00Z',
    receivedAt: '2026-12-27T08:16:00Z',
    lastEventAt: '2026-12-27T08:16:00Z',
    isTest: false,
    attributionVersion: 1,
    attributionModelVersion: 'v2',
    attributionMethod: 'UNMATCHED',
    attributionWindow: null,
    firstWebhookEventId: 'evt-5',
    lastWebhookEventId: 'evt-5',
    createdAt: '2026-12-27T08:16:00Z',
    updatedAt: '2026-12-27T08:16:00Z',
  },
  {
    id: 'cv-4',
    workspaceId: 'ws-1',
    networkAccountId: 'acc-1',
    externalConversionId: 'EXT-9001',
    externalOrderId: 'ORD-9001',
    status: 'APPROVED',
    matchStatus: 'MATCHED',
    attributionLevel: 'CLICK',
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: 'GA-AG-1',
    externalAdId: 'GA-AD-1',
    externalClickId: 'gclid-test',
    campaignId: 'camp-2',
    adgroupId: 'ag-2',
    offerId: 'offer-2',
    campaignLocalDate: '2026-12-26',
    amount: '10.00',
    amountCurrency: 'USD',
    commissionAmount: '1.00',
    commissionCurrency: 'USD',
    conversionTime: '2026-12-26T10:00:00Z',
    receivedAt: '2026-12-26T10:01:00Z',
    lastEventAt: '2026-12-26T10:01:00Z',
    isTest: true,
    attributionVersion: 1,
    attributionModelVersion: 'v2',
    attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
    attributionWindow: '30d',
    firstWebhookEventId: 'evt-6',
    lastWebhookEventId: 'evt-6',
    createdAt: '2026-12-26T10:01:00Z',
    updatedAt: '2026-12-26T10:01:00Z',
  },
  {
    id: 'cv-5',
    workspaceId: 'ws-1',
    networkAccountId: 'acc-1',
    externalConversionId: 'EXT-1005',
    externalOrderId: 'ORD-1005',
    status: 'REJECTED',
    matchStatus: 'MATCHED',
    attributionLevel: 'CAMPAIGN',
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: null,
    externalAdId: null,
    externalClickId: null,
    campaignId: 'camp-2',
    adgroupId: null,
    offerId: 'offer-1',
    campaignLocalDate: '2026-12-25',
    amount: '80.00',
    amountCurrency: 'USD',
    commissionAmount: '0.00',
    commissionCurrency: 'USD',
    conversionTime: '2026-12-25T18:00:00Z',
    receivedAt: '2026-12-25T18:01:00Z',
    lastEventAt: '2026-12-29T12:00:00Z',
    isTest: false,
    attributionVersion: 1,
    attributionModelVersion: 'v2',
    attributionMethod: 'PLATFORM_CAMPAIGN_FALLBACK',
    attributionWindow: '30d',
    firstWebhookEventId: 'evt-7',
    lastWebhookEventId: 'evt-8',
    createdAt: '2026-12-25T18:01:00Z',
    updatedAt: '2026-12-29T12:00:00Z',
  },
];

const ATTRIBUTIONS: Record<string, AttributionView | null> = {
  'cv-1': {
    id: 'attr-1',
    conversionId: 'cv-1',
    attributionVersion: 1,
    isCurrent: true,
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: 'GA-AG-1',
    externalAdId: 'GA-AD-1',
    externalClickId: 'gclid-abc',
    campaignId: 'camp-2',
    adgroupId: 'ag-2',
    internalAdId: 'iad-1',
    offerId: 'offer-1',
    attributionLevel: 'CLICK',
    attributionStatus: 'ATTRIBUTED',
    attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
    attributionWindow: '30d',
    attributionModelVersion: 'v2',
    ruleVersion: 'r1',
    rawSubid: 'camp-2|ag-2|click-abc',
    rawSubid2: null,
    matchedAt: '2026-12-29T15:02:00Z',
    createdAt: '2026-12-29T15:02:00Z',
  },
  'cv-2': {
    id: 'attr-2',
    conversionId: 'cv-2',
    attributionVersion: 2,
    isCurrent: true,
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: 'GA-AG-1',
    externalAdId: 'GA-AD-1',
    externalClickId: 'gclid-def',
    campaignId: 'camp-2',
    adgroupId: 'ag-2',
    internalAdId: 'iad-1',
    offerId: 'offer-1',
    attributionLevel: 'AD',
    attributionStatus: 'ATTRIBUTED',
    attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
    attributionWindow: '30d',
    attributionModelVersion: 'v2',
    ruleVersion: 'r1',
    rawSubid: null,
    rawSubid2: 'ad=GA-AD-1',
    matchedAt: '2026-12-29T09:00:00Z',
    createdAt: '2026-12-29T09:00:00Z',
  },
  'cv-3': null,
  'cv-4': {
    id: 'attr-4',
    conversionId: 'cv-4',
    attributionVersion: 1,
    isCurrent: true,
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: 'GA-AG-1',
    externalAdId: 'GA-AD-1',
    externalClickId: 'gclid-test',
    campaignId: 'camp-2',
    adgroupId: 'ag-2',
    internalAdId: 'iad-1',
    offerId: 'offer-2',
    attributionLevel: 'CLICK',
    attributionStatus: 'ATTRIBUTED',
    attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
    attributionWindow: '30d',
    attributionModelVersion: 'v2',
    ruleVersion: 'r1',
    rawSubid: null,
    rawSubid2: null,
    matchedAt: '2026-12-26T10:01:00Z',
    createdAt: '2026-12-26T10:01:00Z',
  },
  'cv-5': {
    id: 'attr-5',
    conversionId: 'cv-5',
    attributionVersion: 1,
    isCurrent: true,
    trafficSource: 'BONUSARRIVE',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdgroupId: null,
    externalAdId: null,
    externalClickId: null,
    campaignId: 'camp-2',
    adgroupId: null,
    internalAdId: null,
    offerId: 'offer-1',
    attributionLevel: 'CAMPAIGN',
    attributionStatus: 'ATTRIBUTED',
    attributionMethod: 'PLATFORM_CAMPAIGN_FALLBACK',
    attributionWindow: '30d',
    attributionModelVersion: 'v2',
    ruleVersion: 'r1',
    rawSubid: null,
    rawSubid2: null,
    matchedAt: '2026-12-25T18:01:00Z',
    createdAt: '2026-12-25T18:01:00Z',
  },
};

const HISTORY: Record<string, StatusHistoryView[]> = {
  'cv-1': [
    {
      id: 'hist-1',
      conversionId: 'cv-1',
      fromStatus: null,
      toStatus: 'PENDING',
      sourceWebhookEventId: 'evt-1',
      reason: 'first_seen',
      occurredAt: '2026-12-29T15:02:00Z',
      createdAt: '2026-12-29T15:02:00Z',
    },
  ],
  'cv-2': [
    {
      id: 'hist-2a',
      conversionId: 'cv-2',
      fromStatus: null,
      toStatus: 'PENDING',
      sourceWebhookEventId: 'evt-3',
      reason: 'first_seen',
      occurredAt: '2026-12-28T11:31:00Z',
      createdAt: '2026-12-28T11:31:00Z',
    },
    {
      id: 'hist-2b',
      conversionId: 'cv-2',
      fromStatus: 'PENDING',
      toStatus: 'APPROVED',
      sourceWebhookEventId: 'evt-4',
      reason: 'postback approved',
      occurredAt: '2026-12-29T09:00:00Z',
      createdAt: '2026-12-29T09:00:00Z',
    },
  ],
  'cv-3': [
    {
      id: 'hist-3',
      conversionId: 'cv-3',
      fromStatus: null,
      toStatus: 'PENDING',
      sourceWebhookEventId: 'evt-5',
      reason: 'first_seen',
      occurredAt: '2026-12-27T08:16:00Z',
      createdAt: '2026-12-27T08:16:00Z',
    },
  ],
  'cv-4': [],
  'cv-5': [
    {
      id: 'hist-5a',
      conversionId: 'cv-5',
      fromStatus: null,
      toStatus: 'PENDING',
      sourceWebhookEventId: 'evt-7',
      reason: 'first_seen',
      occurredAt: '2026-12-25T18:01:00Z',
      createdAt: '2026-12-25T18:01:00Z',
    },
    {
      id: 'hist-5b',
      conversionId: 'cv-5',
      fromStatus: 'PENDING',
      toStatus: 'REJECTED',
      sourceWebhookEventId: 'evt-8',
      reason: 'postback rejected',
      occurredAt: '2026-12-29T12:00:00Z',
      createdAt: '2026-12-29T12:00:00Z',
    },
  ],
};

function record(overrides: Partial<ReconciliationRecordView>): ReconciliationRecordView {
  return {
    reportDate: '2026-12-29',
    externalAccountId: '1234567890',
    externalCampaignId: 'GA-CAMP-1',
    externalAdGroupId: 'GA-AG-1',
    campaignId: 'camp-2',
    adGroupId: 'ag-2',
    offerId: 'offer-1',
    costCurrency: 'USD',
    clicks: 100,
    impressions: 5000,
    costAmount: '20.00',
    conversionsPending: 1,
    conversionsApproved: 3,
    conversionsRejected: 0,
    conversionsReversed: 0,
    commissionPending: '6.00',
    commissionApproved: '18.00',
    commissionRejected: '0.00',
    commissionReversed: '0.00',
    commissionCurrency: 'USD',
    commissionApprovedNormalized: '18.00',
    fxRate: '1.0000',
    fxSource: 'ECB',
    fxEffectiveDate: '2026-12-29',
    fxVersion: 1,
    roas: '0.9000',
    epc: '0.1800',
    cpa: '6.6667',
    conversionRate: '0.0300',
    status: 'OK',
    dataState: 'FRESH',
    attributionModelVersion: 'v2',
    metricFormulaVersion: 'v2',
    flags: [],
    qualityFlags: [],
    asOf: '2026-12-30T01:00:00Z',
    freshnessAt: '2026-12-30T01:00:00Z',
    completeness: 'COMPLETE',
    groupBy: null,
    ...overrides,
  };
}

const RECORDS: ReconciliationRecordView[] = [
  record({}),
  record({
    reportDate: '2026-12-28',
    externalCampaignId: 'GA-CAMP-2',
    externalAdGroupId: 'GA-AG-2',
    campaignId: 'camp-2',
    adGroupId: 'ag-2',
    offerId: 'offer-2',
    clicks: 60,
    impressions: 3000,
    costAmount: '12.00',
    conversionsPending: 0,
    conversionsApproved: 2,
    commissionApproved: '8.00',
    commissionApprovedNormalized: '8.00',
    roas: '0.6667',
    epc: '0.1333',
    cpa: '6.0000',
    conversionRate: '0.0333',
    status: 'FLAGGED',
    dataState: 'STALE',
    flags: ['MISSING_METRICS_ROWS'],
    qualityFlags: ['GCLID_MISSING'],
    completeness: 'PARTIAL',
    asOf: '2026-12-29T01:00:00Z',
    freshnessAt: '2026-12-29T01:00:00Z',
  }),
  record({
    reportDate: '2026-12-27',
    externalCampaignId: null,
    externalAdGroupId: null,
    campaignId: null,
    adGroupId: null,
    offerId: null,
    clicks: 0,
    impressions: 0,
    costAmount: '0.00',
    conversionsPending: 0,
    conversionsApproved: 0,
    commissionPending: '0.00',
    commissionApproved: '0.00',
    commissionApprovedNormalized: '0.00',
    roas: null,
    epc: null,
    cpa: null,
    conversionRate: null,
    status: 'OK',
    dataState: 'UNKNOWN',
    completeness: 'UNKNOWN',
    asOf: '2026-12-28T01:00:00Z',
    freshnessAt: null,
  }),
];

interface TrackingStore {
  webhookTokens: Map<string, { version: number; revoked: boolean }>;
}

function seedStore(): TrackingStore {
  return { webhookTokens: new Map() };
}

export const trackingStore: TrackingStore = seedStore();

export function resetTrackingStore(): void {
  trackingStore.webhookTokens = new Map();
}

function isAuthed(request: Request): boolean {
  const header = request.headers.get('authorization') ?? '';
  return header === 'Bearer access-1' || header === 'Bearer access-2';
}

/** 角色 fixture：ws-1 = OWNER（tracking:read/manage）；ws-2 = MEMBER（无 tracking:read → 403）。 */
function canTrack(ws: string | readonly string[] | undefined): boolean {
  return ws === 'ws-1';
}

function problem(status: number, code: string, detail?: string): Response {
  return HttpResponse.json({ status, title: 'Error', detail, code }, { status });
}

function conversionDetail(id: string) {
  const conversion = CONVERSIONS.find((item) => item.id === id);
  if (!conversion) return null;
  return {
    conversion,
    currentAttribution: ATTRIBUTIONS[id] ?? null,
    statusHistory: HISTORY[id] ?? [],
  };
}

export const trackingHandlers = [
  http.get(`${API_BASE}/workspaces/:ws/conversions`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const url = new URL(request.url);
    const status = url.searchParams.get('status');
    const matchStatus = url.searchParams.get('matchStatus');
    const campaignId = url.searchParams.get('campaignId');
    const offerId = url.searchParams.get('offerId');
    const isTest = url.searchParams.get('isTest');
    const dateFrom = url.searchParams.get('dateFrom');
    const dateTo = url.searchParams.get('dateTo');
    const page = Number(url.searchParams.get('page') ?? '0');
    const size = Number(url.searchParams.get('size') ?? '20');
    if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 100) {
      return problem(400, 'VALIDATION_FAILED', 'page/size is invalid');
    }
    const filtered = CONVERSIONS.filter((item) => {
      if (status && item.status !== status) return false;
      if (matchStatus && item.matchStatus !== matchStatus) return false;
      if (campaignId && item.campaignId !== campaignId) return false;
      if (offerId && item.offerId !== offerId) return false;
      if (isTest === 'true' && !item.isTest) return false;
      if (isTest === 'false' && item.isTest) return false;
      if (dateFrom || dateTo) {
        if (!item.campaignLocalDate) return false;
        if (dateFrom && item.campaignLocalDate < dateFrom) return false;
        if (dateTo && item.campaignLocalDate > dateTo) return false;
      }
      return true;
    });
    const start = page * size;
    const content = filtered.slice(start, start + size);
    const totalElements = filtered.length;
    return HttpResponse.json({
      content,
      page,
      size,
      totalElements,
      totalPages: Math.max(1, Math.ceil(totalElements / size)),
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/conversions/:conversionId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const detail = conversionDetail(String(params.conversionId));
    if (!detail) return problem(404, 'CONVERSION_NOT_FOUND');
    return HttpResponse.json(detail);
  }),

  http.get(
    `${API_BASE}/workspaces/:ws/conversions/:conversionId/status-history`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const conversion = CONVERSIONS.find((item) => item.id === params.conversionId);
      if (!conversion) return problem(404, 'CONVERSION_NOT_FOUND');
      return HttpResponse.json(HISTORY[String(params.conversionId)] ?? []);
    },
  ),

  http.post(`${API_BASE}/workspaces/:ws/conversions/rematch`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    let body: { conversionIds?: string[]; all?: boolean } = {};
    try {
      body = (await request.json()) as { conversionIds?: string[]; all?: boolean };
    } catch {
      body = {};
    }
    const targets = body.all
      ? CONVERSIONS
      : CONVERSIONS.filter((item) => (body.conversionIds ?? []).includes(item.id));
    const matched = targets.filter((item) => item.matchStatus === 'MATCHED').length;
    const unmatched = targets.length - matched;
    return HttpResponse.json({
      tried: targets.length,
      matched,
      unmatched,
      ambiguous: 0,
      changed: 0,
      truncated: false,
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/reconciliation`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const url = new URL(request.url);
    const dateFrom = url.searchParams.get('dateFrom');
    const dateTo = url.searchParams.get('dateTo');
    if (!dateFrom || !dateTo) {
      return problem(400, 'VALIDATION_FAILED', 'dateFrom and dateTo are required');
    }
    const campaignId = url.searchParams.get('campaignId');
    const offerId = url.searchParams.get('offerId');
    const groupBy = url.searchParams.get('groupBy');
    const items = RECORDS.filter((item) => {
      if (item.reportDate < dateFrom || item.reportDate > dateTo) return false;
      if (campaignId && item.campaignId !== campaignId) return false;
      if (offerId && item.offerId !== offerId) return false;
      return true;
    }).map((item) => ({ ...item, groupBy: groupBy ?? item.groupBy }));
    return HttpResponse.json(items);
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/network-accounts/:accountId/webhook-token`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const account = affiliateStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      const current = trackingStore.webhookTokens.get(account.id);
      const version = (current?.version ?? 0) + 1;
      trackingStore.webhookTokens.set(account.id, { version, revoked: false });
      const slug = account.networkCode.toLowerCase();
      const token = `wht-${account.id}-v${version}`;
      return HttpResponse.json({
        accountId: account.id,
        networkCode: account.networkCode,
        token,
        tokenVersion: version,
        webhookPath: `/api/v1/webhooks/affiliate/${slug}/${token}`,
      });
    },
  ),

  http.delete(
    `${API_BASE}/workspaces/:ws/network-accounts/:accountId/webhook-token`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canTrack(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const account = affiliateStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      const current = trackingStore.webhookTokens.get(account.id);
      if (current) trackingStore.webhookTokens.set(account.id, { ...current, revoked: true });
      return new HttpResponse(null, {
        status: 204,
        headers: { 'Cache-Control': 'no-store' },
      });
    },
  ),
];
