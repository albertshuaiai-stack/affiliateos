import { fromSpringPage, type Page, type SpringPagedResponse } from './adapters';
import { apiRequest } from './client';

/**
 * 4.6 Tracking（F4）API —— 按后端 tracking/web as-built（4.6.4 已合并）对齐：
 * - 转化：GET /conversions（status/matchStatus/campaignId/offerId/isTest/dateFrom/dateTo/page/size；
 *   响应是 Spring Data 形状 {content,page,size,totalElements,totalPages} → 适配为 Page<T>）；
 *   GET /conversions/{id}（详情含 currentAttribution + statusHistory）；GET /conversions/{id}/status-history；
 *   POST /conversions/rematch（tracking:manage；body {conversionIds?, all?, dateFrom?, dateTo?}）；
 * - 对账：GET /reconciliation?campaignId&offerId&dateFrom&dateTo&asOf&groupBy → 记录数组（日期必填）；
 * - Webhook 令牌：POST /network-accounts/{accountId}/webhook-token（创建/轮换：token 只在响应中出现一次）；
 *   DELETE 同路径（吊销 204）；
 * - 读需 tracking:read（OWNER/ADMIN；MEMBER 不授），写需 tracking:manage。
 * 金额/指标是后端 BigDecimal：UI 只按字符串展示，不做前端算术。
 */

export type DecimalValue = string | number | null;

export interface ConversionView {
  id: string;
  workspaceId: string;
  networkAccountId: string;
  externalConversionId: string;
  externalOrderId: string | null;
  status: string;
  matchStatus: string;
  attributionLevel: string;
  trafficSource: string | null;
  externalAccountId: string | null;
  externalCampaignId: string | null;
  externalAdgroupId: string | null;
  externalAdId: string | null;
  externalClickId: string | null;
  campaignId: string | null;
  adgroupId: string | null;
  offerId: string | null;
  campaignLocalDate: string | null;
  amount: DecimalValue;
  amountCurrency: string | null;
  commissionAmount: DecimalValue;
  commissionCurrency: string | null;
  conversionTime: string | null;
  receivedAt: string | null;
  lastEventAt: string | null;
  isTest: boolean;
  attributionVersion: number;
  attributionModelVersion: string | null;
  attributionMethod: string | null;
  attributionWindow: string | null;
  firstWebhookEventId: string | null;
  lastWebhookEventId: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AttributionView {
  id: string;
  conversionId: string;
  attributionVersion: number;
  isCurrent: boolean;
  trafficSource: string | null;
  externalAccountId: string | null;
  externalCampaignId: string | null;
  externalAdgroupId: string | null;
  externalAdId: string | null;
  externalClickId: string | null;
  campaignId: string | null;
  adgroupId: string | null;
  internalAdId: string | null;
  offerId: string | null;
  attributionLevel: string;
  attributionStatus: string;
  attributionMethod: string | null;
  attributionWindow: string | null;
  attributionModelVersion: string | null;
  ruleVersion: string | null;
  rawSubid: string | null;
  rawSubid2: string | null;
  matchedAt: string | null;
  createdAt: string;
}

export interface StatusHistoryView {
  id: string;
  conversionId: string;
  fromStatus: string | null;
  toStatus: string;
  sourceWebhookEventId: string | null;
  reason: string | null;
  occurredAt: string | null;
  createdAt: string;
}

export interface ConversionDetail {
  conversion: ConversionView;
  currentAttribution: AttributionView | null;
  statusHistory: StatusHistoryView[];
}

export interface RematchResult {
  tried: number;
  matched: number;
  unmatched: number;
  ambiguous: number;
  changed: number;
  truncated: boolean;
}

export interface ConversionListParams {
  status?: string;
  matchStatus?: string;
  campaignId?: string;
  offerId?: string;
  isTest?: boolean;
  dateFrom?: string;
  dateTo?: string;
  page?: number;
  size?: number;
}

export interface RematchBody {
  conversionIds?: string[];
  all?: boolean;
  dateFrom?: string;
  dateTo?: string;
}

/* ---------------------------------------------------------------- Reconciliation */

export interface ReconciliationRecordView {
  reportDate: string;
  externalAccountId: string | null;
  externalCampaignId: string | null;
  externalAdGroupId: string | null;
  campaignId: string | null;
  adGroupId: string | null;
  offerId: string | null;
  costCurrency: string | null;
  clicks: number | null;
  impressions: number | null;
  costAmount: DecimalValue;
  conversionsPending: number;
  conversionsApproved: number;
  conversionsRejected: number;
  conversionsReversed: number;
  commissionPending: DecimalValue;
  commissionApproved: DecimalValue;
  commissionRejected: DecimalValue;
  commissionReversed: DecimalValue;
  commissionCurrency: string | null;
  commissionApprovedNormalized: DecimalValue;
  fxRate: DecimalValue;
  fxSource: string | null;
  fxEffectiveDate: string | null;
  fxVersion: number | null;
  roas: DecimalValue;
  epc: DecimalValue;
  cpa: DecimalValue;
  conversionRate: DecimalValue;
  status: string;
  dataState: string;
  attributionModelVersion: string | null;
  metricFormulaVersion: string | null;
  flags: string[];
  qualityFlags: string[];
  asOf: string | null;
  freshnessAt: string | null;
  completeness: string | null;
  groupBy: string | null;
}

export interface ReconciliationParams {
  campaignId?: string;
  offerId?: string;
  dateFrom: string;
  dateTo: string;
  asOf?: string;
  groupBy?: string;
}

/* ---------------------------------------------------------------- Webhook token */

export interface WebhookTokenView {
  accountId: string;
  networkCode: string | null;
  token: string;
  tokenVersion: number;
  webhookPath: string;
}

/* ---------------------------------------------------------------- functions */

function scope(workspaceId: string): string {
  return `/workspaces/${encodeURIComponent(workspaceId)}`;
}

function queryString(params: Record<string, string | number | boolean | undefined | null>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue;
    search.set(key, String(value));
  }
  const text = search.toString();
  return text === '' ? '' : `?${text}`;
}

export async function listConversions(
  workspaceId: string,
  params: ConversionListParams = {},
): Promise<Page<ConversionView>> {
  const response = await apiRequest<SpringPagedResponse<ConversionView>>(
    `${scope(workspaceId)}/conversions${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function getConversion(
  workspaceId: string,
  conversionId: string,
): Promise<ConversionDetail> {
  return apiRequest<ConversionDetail>(
    `${scope(workspaceId)}/conversions/${encodeURIComponent(conversionId)}`,
  );
}

export function listConversionStatusHistory(
  workspaceId: string,
  conversionId: string,
): Promise<StatusHistoryView[]> {
  return apiRequest<StatusHistoryView[]>(
    `${scope(workspaceId)}/conversions/${encodeURIComponent(conversionId)}/status-history`,
  );
}

export function rematchConversions(workspaceId: string, body: RematchBody): Promise<RematchResult> {
  return apiRequest<RematchResult>(`${scope(workspaceId)}/conversions/rematch`, {
    method: 'POST',
    body,
  });
}

export function listReconciliation(
  workspaceId: string,
  params: ReconciliationParams,
): Promise<ReconciliationRecordView[]> {
  return apiRequest<ReconciliationRecordView[]>(
    `${scope(workspaceId)}/reconciliation${queryString({ ...params })}`,
  );
}

/** 创建或轮换 webhook 令牌：原始 token 只在本次响应中出现（之后不可再查看；旧 token 立即失效）。 */
export function createOrRotateWebhookToken(
  workspaceId: string,
  accountId: string,
): Promise<WebhookTokenView> {
  return apiRequest<WebhookTokenView>(
    `${scope(workspaceId)}/network-accounts/${encodeURIComponent(accountId)}/webhook-token`,
    { method: 'POST' },
  );
}

/** 吊销 webhook 令牌（204；不可恢复；该账号回调立即失效）。 */
export function revokeWebhookToken(workspaceId: string, accountId: string): Promise<void> {
  return apiRequest<void>(
    `${scope(workspaceId)}/network-accounts/${encodeURIComponent(accountId)}/webhook-token`,
    { method: 'DELETE' },
  );
}
