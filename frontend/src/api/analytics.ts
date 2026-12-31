import { fromSpringPage, type Page, type SpringPagedResponse } from './adapters';
import { apiRequest, buildApiUrl } from './client';
import { ApiError, problemMessage, toProblemDetail } from './problem';
import { getAccessToken, refreshAccessToken } from './session';

/** 4.10 Analytics（已落地：4.10.1/4.10.2 数据层 + 刷新/新鲜度/显示设置；指标查询接口后续批次）。 */

export interface AnalyticsSourceFreshness {
  lastSuccessAt: string | null;
  maxMetricDate: string | null;
  lagSeconds: number | null;
  stale: boolean;
}

/** GET /workspaces/{ws}/analytics/data-freshness */
export interface AnalyticsFreshness {
  cost: AnalyticsSourceFreshness;
  conversion: AnalyticsSourceFreshness;
  revenue: AnalyticsSourceFreshness;
  lastRefreshRunId: string | null;
  overallStale: boolean;
}

/** GET /workspaces/{ws}/analytics/refresh-runs（Spring 分页） */
export interface RefreshRun {
  refreshRunId: string;
  workspaceId: string;
  triggerType: string;
  sourceScope: string;
  windowFrom: string | null;
  windowTo: string | null;
  status: string;
  formulaVersion: string;
  daysTotal: number;
  daysSucceeded: number;
  daysFailed: number;
  rowsWritten: number;
  errorSummary: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
}

/** POST /workspaces/{ws}/analytics/refresh（Phase A 同步返回 200；4.10.7 接调度后改异步） */
export interface AnalyticsRefreshRequest {
  windowFrom?: string;
  windowTo?: string;
  sourceScope?: string;
}

export interface AnalyticsRefreshResult {
  refreshRunId: string;
  status: string;
}

/** GET/PUT /workspaces/{ws}/analytics/settings */
export interface ReportingSettings {
  workspaceId: string;
  displayTimezone: string;
  weekStart: number;
  updatedBy: string | null;
  updatedAt: string | null;
}

export interface ReportingSettingsUpdate {
  displayTimezone?: string;
  weekStart?: number;
}

/** ===== 4.10.4 查询层（overview / performance；形状对齐 AnalyticsReportViews；金额/比率为 6 位字符串或 null） ===== */

export interface AnalyticsReportFreshness {
  lastRefreshRunId: string | null;
  lastSuccessAt: string | null;
  maxMetricDate: string | null;
}

export interface AnalyticsReportMeta {
  dateFrom: string;
  dateTo: string;
  currency: string | null;
  generatedAt: string;
  freshness: AnalyticsReportFreshness;
  formulaVersion: string;
  timezoneNote: string | null;
  dataState: string;
  flags: string[];
  disclosure: string;
}

export interface AnalyticsConversions {
  approved: number;
  pending: number;
  rejected: number;
  reversed: number;
}

export interface AnalyticsCommission {
  approved: string | null;
  pending: string | null;
  rejected: string | null;
  reversed: string | null;
}

export interface AnalyticsUnmatched {
  conversions: number;
  commission: string | null;
}

export interface AnalyticsTotals {
  impressions: number;
  clicks: number;
  cost: string | null;
  conversions: AnalyticsConversions;
  commission: AnalyticsCommission;
  unmatched: AnalyticsUnmatched;
}

export interface AnalyticsKpis {
  ctr: string | null;
  cvr: string | null;
  cpa: string | null;
  epc: string | null;
  roas: string | null;
  roi: string | null;
  contributionMargin: string | null;
}

export interface AnalyticsCurrencyBreakdown {
  currency: string;
  totals: AnalyticsTotals;
  kpis: AnalyticsKpis;
}

/** GET /workspaces/{ws}/analytics/overview（无 currency 时 totals/kpis 为 null → 用 byCurrency[]） */
export interface AnalyticsOverview {
  meta: AnalyticsReportMeta;
  totals: AnalyticsTotals | null;
  kpis: AnalyticsKpis | null;
  byCurrency: AnalyticsCurrencyBreakdown[];
}

export interface AnalyticsPerformanceKey {
  id: string | null;
  label: string | null;
  type: string | null;
}

export interface AnalyticsPerformanceMeasures {
  impressions: number;
  clicks: number;
  cost: string | null;
  conversions: AnalyticsConversions;
  commission: AnalyticsCommission;
}

export interface AnalyticsPerformanceRow {
  key: AnalyticsPerformanceKey;
  currency: string;
  measures: AnalyticsPerformanceMeasures;
  kpis: AnalyticsKpis;
}

/** GET /workspaces/{ws}/analytics/performance（Spring 分页形状） */
export interface AnalyticsPerformance {
  meta: AnalyticsReportMeta;
  rows: AnalyticsPerformanceRow[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface AnalyticsOverviewParams {
  dateFrom?: string;
  dateTo?: string;
  currency?: string;
}

export interface AnalyticsPerformanceParams extends AnalyticsOverviewParams {
  groupBy: string;
  status?: string;
  sortBy?: string;
  desc?: boolean;
  page?: number;
  size?: number;
}

export function getAnalyticsOverview(
  workspaceId: string,
  params: AnalyticsOverviewParams = {},
): Promise<AnalyticsOverview> {
  return apiRequest<AnalyticsOverview>(
    `${scope(workspaceId)}/overview${queryString({
      dateFrom: params.dateFrom,
      dateTo: params.dateTo,
      currency: params.currency,
    })}`,
  );
}

export function getAnalyticsPerformance(
  workspaceId: string,
  params: AnalyticsPerformanceParams,
): Promise<AnalyticsPerformance> {
  return apiRequest<AnalyticsPerformance>(
    `${scope(workspaceId)}/performance${queryString({
      groupBy: params.groupBy,
      dateFrom: params.dateFrom,
      dateTo: params.dateTo,
      currency: params.currency,
      status: params.status,
      sortBy: params.sortBy,
      desc: params.desc,
      page: params.page,
      size: params.size,
    })}`,
  );
}

/** ===== 4.10.6 导出（异步 job / CSV 下载；全部 analytics:export，no-store；不返回 file_ref） ===== */

/** Phase A 仅 OVERVIEW_TREND / CAMPAIGN_PERFORMANCE 可用（REVENUE/ANOMALIES 预留，后端 400）。 */
export type AnalyticsExportReportType = 'OVERVIEW_TREND' | 'CAMPAIGN_PERFORMANCE';

export interface AnalyticsExportParams {
  dateFrom: string;
  dateTo: string;
  currency?: string;
}

export interface AnalyticsExportCreateRequest {
  reportType: AnalyticsExportReportType;
  params: AnalyticsExportParams;
}

/** POST /exports 202 响应（异步 job）；status 为 QUEUED。 */
export interface AnalyticsExportQueued {
  exportId: string;
  status: string;
}

export interface AnalyticsExportJob {
  exportId: string;
  reportType: string | null;
  params: Record<string, unknown> | null;
  status: string | null;
  rowCount: number | null;
  fileSizeBytes: number | null;
  errorCode: string | null;
  errorMessage: string | null;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  expiresAt: string | null;
  downloadedCount: number;
  requestedBy: string | null;
}

export function createAnalyticsExport(
  workspaceId: string,
  body: AnalyticsExportCreateRequest,
  idempotencyKey: string,
): Promise<AnalyticsExportQueued> {
  return apiRequest<AnalyticsExportQueued>(`${scope(workspaceId)}/exports`, {
    method: 'POST',
    body,
    headers: { 'Idempotency-Key': idempotencyKey },
  });
}

export async function listAnalyticsExports(
  workspaceId: string,
  params: { status?: string; page?: number; size?: number } = {},
): Promise<Page<AnalyticsExportJob>> {
  const response = await apiRequest<SpringPagedResponse<AnalyticsExportJob>>(
    `${scope(workspaceId)}/exports${queryString({
      status: params.status,
      page: params.page,
      size: params.size,
    })}`,
  );
  return fromSpringPage(response);
}

export function getAnalyticsExport(
  workspaceId: string,
  exportId: string,
): Promise<AnalyticsExportJob> {
  return apiRequest<AnalyticsExportJob>(`${scope(workspaceId)}/exports/${exportId}`);
}

/**
 * 下载导出 CSV：fetch + JWT → Blob（token 不进 URL/不落存储）；401 时 refresh 一次后重放；
 * 错误按 ProblemDetail code 抛 ApiError（409 NOT_READY/FAILED/EXPIRED 由页面映射中文）。
 */
export async function downloadAnalyticsExport(
  workspaceId: string,
  exportId: string,
): Promise<{ blob: Blob; filename: string }> {
  const url = buildApiUrl(`${scope(workspaceId)}/exports/${exportId}/download`);
  const send = async (): Promise<Response> => {
    const token = await getAccessToken();
    return fetch(url, {
      headers: token ? { Authorization: `Bearer ${token}` } : undefined,
      credentials: 'same-origin',
    });
  };
  let response = await send();
  if (response.status === 401) {
    const refreshed = await refreshAccessToken().catch(() => null);
    if (refreshed) response = await send();
  }
  if (!response.ok) {
    let payload: unknown;
    try {
      payload = await response.json();
    } catch {
      payload = undefined;
    }
    const problem = toProblemDetail(payload);
    const status = response.status;
    throw new ApiError({
      status,
      code: problem?.code ?? `HTTP_${status}`,
      message: problemMessage(problem?.code, status, problem?.detail),
      detail: problem?.detail,
      body: payload,
    });
  }
  const blob = await response.blob();
  const disposition = response.headers.get('content-disposition') ?? '';
  const match = /filename="?([^";]+)"?/i.exec(disposition);
  return { blob, filename: match?.[1] ?? `analytics-export-${exportId}.csv` };
}

function scope(workspaceId: string): string {
  return `/workspaces/${workspaceId}/analytics`;
}

function queryString(params: Record<string, string | number | boolean | undefined>): string {
  const entries = Object.entries(params).filter(([, value]) => value !== undefined && value !== '');
  if (entries.length === 0) return '';
  const search = new URLSearchParams();
  for (const [key, value] of entries) search.set(key, String(value));
  return `?${search.toString()}`;
}

export function getAnalyticsFreshness(workspaceId: string): Promise<AnalyticsFreshness> {
  return apiRequest<AnalyticsFreshness>(`${scope(workspaceId)}/data-freshness`);
}

export async function listRefreshRuns(
  workspaceId: string,
  params: { status?: string; page?: number; size?: number } = {},
): Promise<Page<RefreshRun>> {
  const response = await apiRequest<SpringPagedResponse<RefreshRun>>(
    `${scope(workspaceId)}/refresh-runs${queryString({
      status: params.status,
      page: params.page,
      size: params.size,
    })}`,
  );
  return fromSpringPage(response);
}

export function getRefreshRun(workspaceId: string, runId: string): Promise<RefreshRun> {
  return apiRequest<RefreshRun>(`${scope(workspaceId)}/refresh-runs/${runId}`);
}

export function requestAnalyticsRefresh(
  workspaceId: string,
  body: AnalyticsRefreshRequest = {},
): Promise<AnalyticsRefreshResult> {
  return apiRequest<AnalyticsRefreshResult>(`${scope(workspaceId)}/refresh`, {
    method: 'POST',
    body,
  });
}

export function getReportingSettings(workspaceId: string): Promise<ReportingSettings> {
  return apiRequest<ReportingSettings>(`${scope(workspaceId)}/settings`);
}

export function updateReportingSettings(
  workspaceId: string,
  body: ReportingSettingsUpdate,
): Promise<ReportingSettings> {
  return apiRequest<ReportingSettings>(`${scope(workspaceId)}/settings`, {
    method: 'PUT',
    body,
  });
}
