import { fromSpringPage, type Page, type SpringPagedResponse } from './adapters';
import { apiRequest } from './client';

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

function scope(workspaceId: string): string {
  return `/workspaces/${workspaceId}/analytics`;
}

function queryString(params: Record<string, string | number | undefined>): string {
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
