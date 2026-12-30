import { fromSpringPage, type Page, type SpringPagedResponse } from './adapters';
import { apiRequest } from './client';

/**
 * 4.4 Campaign（F3）API —— 按后端 campaign/web 的 DTO 对齐（as-built @ main，含 G1 合并后代码）：
 * - Campaign：GET/POST /campaigns（分页 content/page/size/totalElements/totalPages）；GET/PUT /campaigns/{id}（详情含 offer 摘要 + mappings）；
 *   POST /campaigns/{id}/{pause|resume|complete|archive}；POST/GET /campaigns/{id}/ad-groups；PUT /ad-groups/{adGroupId}
 * - Launch Task：POST/GET /campaigns/{id}/launch-tasks（列表最多 100 条；无单独详情接口）
 * - Tracking Link：POST/GET /campaigns/{id}/tracking-links；PUT /tracking-links/{linkId}（shortPath=/api/v1/t/{shortCode}，finalUrl 由后端拼好 UTM）
 * - Placement：POST/GET /campaigns/{id}/placements；PUT /placements/{placementId}
 * - Traffic Source：GET /traffic-sources；/traffic-source-accounts（GET 需 campaigns:manage；POST 201 返回一次性 token；rotate-token；revoke）
 * 所有读取需 campaigns:read（traffic-source-accounts 例外：需 campaigns:manage）；写操作需 campaigns:manage。
 * 金额（dailyBudget/targetValue）是后端 BigDecimal：JSON 里是数字，UI 只按字符串展示/提交，不做前端算术。
 */

export type DecimalValue = string | number | null;

export interface AdGroup {
  id: string;
  campaignId: string;
  name: string;
  status: string;
  createdAt: string;
  updatedAt: string;
}

export interface Campaign {
  id: string;
  workspaceId: string;
  trafficSourceId: string;
  trafficSourceCode: string;
  offerId: string;
  offerName: string;
  name: string;
  code: string;
  description: string | null;
  status: string;
  country: string;
  language: string | null;
  dailyBudget: DecimalValue;
  budgetCurrency: string | null;
  targetType: string;
  targetValue: DecimalValue;
  startDate: string | null;
  endDate: string | null;
  autoTagging: boolean;
  tags: string[];
  adGroups: AdGroup[];
  createdAt: string;
  updatedAt: string;
}

export interface OfferSummary {
  offerId: string;
  name: string;
  externalOfferId: string | null;
  landingUrl: string;
  trackingUrl: string;
  countries: string[];
  status: string;
  networkAccountId: string;
  networkCode: string;
  accountExternalAccountId: string | null;
}

export interface CampaignMapping {
  id: string;
  trafficSource: string;
  externalAccountId: string;
  externalCampaignId: string | null;
  externalAdgroupId: string | null;
  externalAdId: string | null;
  campaignId: string;
  adgroupId: string | null;
  adId: string | null;
  offerId: string | null;
  country: string | null;
  externalStatus: string | null;
  externalStatusAt: string | null;
  lastSyncedAt: string | null;
  mappingStatus: string;
  createdAt: string;
  updatedAt: string;
}

export interface CampaignDetail {
  campaign: Campaign;
  offer: OfferSummary | null;
  mappings: CampaignMapping[];
}

export interface LaunchTask {
  id: string;
  workspaceId: string;
  campaignId: string;
  adGroupId: string | null;
  adId: string | null;
  trafficSource: string;
  trafficSourceAccountId: string;
  action: string;
  status: string;
  payload: Record<string, unknown> | null;
  payloadDigest: string;
  approvalId: string | null;
  decisionId: string | null;
  attempt: number;
  leaseUntil: string | null;
  errorCategory: string | null;
  errorCode: string | null;
  errorSummary: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface TrackingLink {
  id: string;
  workspaceId: string;
  campaignId: string;
  offerId: string | null;
  placementId: string | null;
  trafficSourceId: string | null;
  destinationUrl: string;
  utmSource: string | null;
  utmMedium: string | null;
  utmCampaign: string | null;
  utmContent: string | null;
  utmTerm: string | null;
  shortCode: string;
  shortPath: string;
  finalUrl: string;
  status: string;
  createdAt: string;
  updatedAt: string;
}

export interface Placement {
  id: string;
  workspaceId: string;
  campaignId: string;
  sourceId: string;
  sourceCode: string;
  name: string;
  placementType: string;
  externalPlacementId: string | null;
  country: string | null;
  status: string;
  createdAt: string;
  updatedAt: string;
}

export interface TrafficSource {
  id: string;
  code: string;
  name: string;
  type: string;
  status: string;
}

export interface TrafficSourceAccount {
  id: string;
  workspaceId: string;
  trafficSource: string;
  externalAccountId: string;
  name: string;
  currency: string;
  timezone: string;
  status: string;
  adsPushEnabled: boolean;
  tokenVersion: number;
  lastPushAt: string | null;
  /** 仅创建/轮换响应带一次性 token；列表/吊销响应没有该字段 */
  token?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CampaignListParams {
  page?: number;
  size?: number;
  offerId?: string;
  status?: string;
  country?: string;
  tag?: string;
  googleAdsCustomerId?: string;
  includeArchived?: boolean;
}

export interface CreateCampaignBody {
  offerId: string;
  name: string;
  code?: string;
  description?: string;
  country: string;
  language?: string;
  dailyBudget?: string;
  budgetCurrency?: string;
  targetType?: string;
  targetValue?: string;
  startDate?: string;
  endDate?: string;
  tags?: string[];
  adGroupName?: string;
  trafficSourceCode?: string;
}

export interface UpdateCampaignBody {
  name?: string;
  description?: string;
  dailyBudget?: string;
  budgetCurrency?: string;
  targetType?: string;
  targetValue?: string;
  startDate?: string;
  endDate?: string;
  tags?: string[];
}

export interface CreateAdGroupBody {
  name: string;
}

export interface UpdateAdGroupBody {
  name?: string;
  status?: string;
}

export interface CreateLaunchTaskBody {
  action: string;
  trafficSourceAccountId: string;
  adGroupId?: string | null;
}

export interface CreateTrackingLinkBody {
  destinationUrl: string;
  placementId?: string;
  trafficSourceId?: string;
  utmSource?: string;
  utmMedium?: string;
  utmCampaign?: string;
  utmContent?: string;
  utmTerm?: string;
}

export interface UpdateTrackingLinkBody {
  destinationUrl?: string;
  utmSource?: string;
  utmMedium?: string;
  utmCampaign?: string;
  utmContent?: string;
  utmTerm?: string;
  status?: string;
}

export interface CreatePlacementBody {
  sourceId: string;
  name: string;
  placementType: string;
  externalPlacementId?: string;
  country?: string;
}

export interface UpdatePlacementBody {
  name?: string;
  externalPlacementId?: string;
  country?: string;
  status?: string;
}

export interface CreateTrafficSourceAccountBody {
  trafficSourceCode?: string;
  externalAccountId: string;
  name: string;
  currency: string;
  timezone: string;
}

export type CampaignAction = 'pause' | 'resume' | 'complete' | 'archive';

function queryString(params: Record<string, string | number | boolean | undefined | null>): string {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value === undefined || value === null || value === '') return;
    search.set(key, String(value));
  });
  const text = search.toString();
  return text.length > 0 ? `?${text}` : '';
}

function scope(workspaceId: string): string {
  return `/workspaces/${encodeURIComponent(workspaceId)}`;
}

/* ---------------------------------------------------------------- Campaigns */

export async function listCampaigns(
  workspaceId: string,
  params: CampaignListParams = {},
): Promise<Page<Campaign>> {
  const response = await apiRequest<SpringPagedResponse<Campaign>>(
    `${scope(workspaceId)}/campaigns${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function createCampaign(workspaceId: string, body: CreateCampaignBody): Promise<Campaign> {
  return apiRequest<Campaign>(`${scope(workspaceId)}/campaigns`, { method: 'POST', body });
}

export function getCampaign(workspaceId: string, campaignId: string): Promise<CampaignDetail> {
  return apiRequest<CampaignDetail>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}`,
  );
}

export function updateCampaign(
  workspaceId: string,
  campaignId: string,
  body: UpdateCampaignBody,
): Promise<Campaign> {
  return apiRequest<Campaign>(`${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}`, {
    method: 'PUT',
    body,
  });
}

/** 状态动作：pause（ACTIVE→PAUSED）/ resume（PAUSED→ACTIVE）/ complete（ACTIVE|PAUSED→COMPLETED）/ archive（→ARCHIVED）。 */
export function campaignAction(
  workspaceId: string,
  campaignId: string,
  action: CampaignAction,
): Promise<Campaign> {
  return apiRequest<Campaign>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/${action}`,
    { method: 'POST' },
  );
}

/* ---------------------------------------------------------------- Ad groups */

export function listAdGroups(workspaceId: string, campaignId: string): Promise<AdGroup[]> {
  return apiRequest<AdGroup[]>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/ad-groups`,
  );
}

export function createAdGroup(
  workspaceId: string,
  campaignId: string,
  body: CreateAdGroupBody,
): Promise<AdGroup> {
  return apiRequest<AdGroup>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/ad-groups`,
    { method: 'POST', body },
  );
}

export function updateAdGroup(
  workspaceId: string,
  adGroupId: string,
  body: UpdateAdGroupBody,
): Promise<AdGroup> {
  return apiRequest<AdGroup>(`${scope(workspaceId)}/ad-groups/${encodeURIComponent(adGroupId)}`, {
    method: 'PUT',
    body,
  });
}

/* ---------------------------------------------------------------- Launch tasks */

export function listLaunchTasks(workspaceId: string, campaignId: string): Promise<LaunchTask[]> {
  return apiRequest<LaunchTask[]>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/launch-tasks`,
  );
}

export function createLaunchTask(
  workspaceId: string,
  campaignId: string,
  body: CreateLaunchTaskBody,
): Promise<LaunchTask> {
  return apiRequest<LaunchTask>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/launch-tasks`,
    { method: 'POST', body },
  );
}

/* ---------------------------------------------------------------- Tracking links */

export function listTrackingLinks(
  workspaceId: string,
  campaignId: string,
): Promise<TrackingLink[]> {
  return apiRequest<TrackingLink[]>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/tracking-links`,
  );
}

export function createTrackingLink(
  workspaceId: string,
  campaignId: string,
  body: CreateTrackingLinkBody,
): Promise<TrackingLink> {
  return apiRequest<TrackingLink>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/tracking-links`,
    { method: 'POST', body },
  );
}

export function updateTrackingLink(
  workspaceId: string,
  linkId: string,
  body: UpdateTrackingLinkBody,
): Promise<TrackingLink> {
  return apiRequest<TrackingLink>(
    `${scope(workspaceId)}/tracking-links/${encodeURIComponent(linkId)}`,
    { method: 'PUT', body },
  );
}

/* ---------------------------------------------------------------- Placements */

export function listPlacements(workspaceId: string, campaignId: string): Promise<Placement[]> {
  return apiRequest<Placement[]>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/placements`,
  );
}

export function createPlacement(
  workspaceId: string,
  campaignId: string,
  body: CreatePlacementBody,
): Promise<Placement> {
  return apiRequest<Placement>(
    `${scope(workspaceId)}/campaigns/${encodeURIComponent(campaignId)}/placements`,
    { method: 'POST', body },
  );
}

export function updatePlacement(
  workspaceId: string,
  placementId: string,
  body: UpdatePlacementBody,
): Promise<Placement> {
  return apiRequest<Placement>(
    `${scope(workspaceId)}/placements/${encodeURIComponent(placementId)}`,
    { method: 'PUT', body },
  );
}

/* ---------------------------------------------------------------- Traffic sources / accounts */

export function listTrafficSources(workspaceId: string): Promise<TrafficSource[]> {
  return apiRequest<TrafficSource[]>(`${scope(workspaceId)}/traffic-sources`);
}

export function listTrafficSourceAccounts(workspaceId: string): Promise<TrafficSourceAccount[]> {
  return apiRequest<TrafficSourceAccount[]>(`${scope(workspaceId)}/traffic-source-accounts`);
}

export function createTrafficSourceAccount(
  workspaceId: string,
  body: CreateTrafficSourceAccountBody,
): Promise<TrafficSourceAccount> {
  return apiRequest<TrafficSourceAccount>(`${scope(workspaceId)}/traffic-source-accounts`, {
    method: 'POST',
    body,
  });
}

/** 轮换 token：响应里的 token 仅此一次返回（之后不可再查看）。 */
export function rotateTrafficSourceAccountToken(
  workspaceId: string,
  accountId: string,
): Promise<TrafficSourceAccount> {
  return apiRequest<TrafficSourceAccount>(
    `${scope(workspaceId)}/traffic-source-accounts/${encodeURIComponent(accountId)}/rotate-token`,
    { method: 'POST' },
  );
}

export function revokeTrafficSourceAccount(
  workspaceId: string,
  accountId: string,
): Promise<TrafficSourceAccount> {
  return apiRequest<TrafficSourceAccount>(
    `${scope(workspaceId)}/traffic-source-accounts/${encodeURIComponent(accountId)}/revoke`,
    { method: 'POST' },
  );
}
