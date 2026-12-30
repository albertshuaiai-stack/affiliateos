import { fromSpringPage, type Page, type SpringPagedResponse } from './adapters';
import { apiRequest } from './client';

/**
 * 4.3 Affiliate 主数据 API（F2；按后端 affiliate/web 的 DTO 对齐，as-built @ main）：
 * - 网络目录 GET /api/v1/workspaces/{ws}/affiliate-networks（数组，非分页；status 过滤）
 * - 网络账号 /network-accounts（分页；PUT /{id}/credentials、DELETE /{id}/credentials 仅 affiliate:credentials_manage）
 * - Programs /programs（分页；PUT /{id} 支持 status 归档）
 * - Offers /offers（分页；PUT /{id} 支持 status 归档）
 * - 佣金规则 /offers/{offerId}/commission-rules（分页）；/commission-rules/{ruleId}（GET/PUT/archive）
 * 所有读取需 affiliate:read；写操作需 affiliate:manage（凭证需 affiliate:credentials_manage）。
 * 金额/费率 BigDecimal 在 UI 一律按字符串处理（不做 JavaScript 浮点运算）。
 */

export interface AffiliateNetwork {
  id: string;
  code: string;
  name: string;
  websiteUrl: string | null;
  defaultCurrency: string | null;
  status: string;
}

export interface NetworkAccount {
  id: string;
  networkId: string;
  networkCode: string;
  label: string;
  externalAccountId: string | null;
  status: string;
  credentialStatus: string;
  syncStatus: string;
  createdAt: string;
  updatedAt: string;
}

export interface CredentialStatus {
  credentialStatus: string;
  credentialVersion: number;
  updatedAt: string;
}

export interface Program {
  id: string;
  workspaceId: string;
  networkAccountId: string;
  networkCode: string;
  externalProgramId: string | null;
  name: string;
  advertiserName: string | null;
  programUrl: string | null;
  status: string;
  source: string | null;
  lastSyncedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface Offer {
  id: string;
  programId: string;
  networkAccountId: string;
  externalOfferId: string | null;
  name: string;
  description: string | null;
  landingUrl: string;
  trackingUrl: string;
  termsUrl: string | null;
  countries: string[];
  category: string | null;
  currency: string | null;
  status: string;
  source: string | null;
  lastSyncedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface CommissionRuleTier {
  tierOrder: number;
  fromAmount: string | number;
  toAmount: string | number | null;
  rate: string | number;
}

export interface CommissionRule {
  id: string;
  offerId: string;
  ruleType: string;
  rate: string | number | null;
  currency: string;
  effectiveFrom: string;
  effectiveTo: string | null;
  status: string;
  version: number;
  source: string | null;
  externalRuleId: string | null;
  tiers: CommissionRuleTier[];
  createdAt: string;
  updatedAt: string;
}

export interface CreateNetworkAccountBody {
  networkId: string;
  label: string;
  externalAccountId?: string;
}

export interface UpdateNetworkAccountBody {
  label?: string;
  /** 传空串可清空外部账号 ID（后端 trim 后归一为 null） */
  externalAccountId?: string;
  status?: string;
}

export interface CreateProgramBody {
  networkAccountId: string;
  name: string;
  externalProgramId?: string;
  advertiserName?: string;
  programUrl?: string;
}

export interface UpdateProgramBody {
  name?: string;
  advertiserName?: string;
  programUrl?: string;
  status?: string;
}

export interface CreateOfferBody {
  programId: string;
  name: string;
  externalOfferId?: string;
  description?: string;
  landingUrl: string;
  trackingUrl: string;
  termsUrl?: string;
  countries?: string[];
  category?: string;
  currency?: string;
}

export interface UpdateOfferBody {
  externalOfferId?: string;
  name?: string;
  description?: string;
  landingUrl?: string;
  trackingUrl?: string;
  termsUrl?: string;
  countries?: string[];
  category?: string;
  currency?: string;
  status?: string;
}

export interface CommissionRuleTierInput {
  tierOrder: number;
  fromAmount: string;
  toAmount?: string | null;
  rate: string;
}

export interface UpsertCommissionRuleBody {
  ruleType: string;
  rate?: string | null;
  currency: string;
  effectiveFrom: string;
  effectiveTo?: string | null;
  tiers?: CommissionRuleTierInput[];
}

export interface NetworkAccountListParams {
  page?: number;
  size?: number;
  networkId?: string;
  status?: string;
}

export interface ProgramListParams {
  page?: number;
  size?: number;
  networkAccountId?: string;
  status?: string;
  includeArchived?: boolean;
}

export interface OfferListParams {
  page?: number;
  size?: number;
  programId?: string;
  status?: string;
  includeArchived?: boolean;
}

export interface CommissionRuleListParams {
  page?: number;
  size?: number;
  includeArchived?: boolean;
}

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

/* ---------------------------------------------------------------- Networks */

export function listAffiliateNetworks(
  workspaceId: string,
  params: { status?: string } = {},
): Promise<AffiliateNetwork[]> {
  return apiRequest<AffiliateNetwork[]>(
    `${scope(workspaceId)}/affiliate-networks${queryString({ status: params.status })}`,
  );
}

/* ---------------------------------------------------------------- Network accounts */

export async function listNetworkAccounts(
  workspaceId: string,
  params: NetworkAccountListParams = {},
): Promise<Page<NetworkAccount>> {
  const response = await apiRequest<SpringPagedResponse<NetworkAccount>>(
    `${scope(workspaceId)}/network-accounts${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function getNetworkAccount(workspaceId: string, accountId: string): Promise<NetworkAccount> {
  return apiRequest<NetworkAccount>(
    `${scope(workspaceId)}/network-accounts/${encodeURIComponent(accountId)}`,
  );
}

export function createNetworkAccount(
  workspaceId: string,
  body: CreateNetworkAccountBody,
): Promise<NetworkAccount> {
  return apiRequest<NetworkAccount>(`${scope(workspaceId)}/network-accounts`, {
    method: 'POST',
    body,
  });
}

export function updateNetworkAccount(
  workspaceId: string,
  accountId: string,
  body: UpdateNetworkAccountBody,
): Promise<NetworkAccount> {
  return apiRequest<NetworkAccount>(
    `${scope(workspaceId)}/network-accounts/${encodeURIComponent(accountId)}`,
    { method: 'PUT', body },
  );
}

export function putNetworkAccountCredentials(
  workspaceId: string,
  accountId: string,
  credentials: Record<string, string>,
): Promise<CredentialStatus> {
  return apiRequest<CredentialStatus>(
    `${scope(workspaceId)}/network-accounts/${encodeURIComponent(accountId)}/credentials`,
    { method: 'PUT', body: { credentials } },
  );
}

export function deleteNetworkAccountCredentials(
  workspaceId: string,
  accountId: string,
): Promise<void> {
  return apiRequest<void>(
    `${scope(workspaceId)}/network-accounts/${encodeURIComponent(accountId)}/credentials`,
    { method: 'DELETE' },
  );
}

/* ---------------------------------------------------------------- Programs */

export async function listPrograms(
  workspaceId: string,
  params: ProgramListParams = {},
): Promise<Page<Program>> {
  const response = await apiRequest<SpringPagedResponse<Program>>(
    `${scope(workspaceId)}/programs${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function getProgram(workspaceId: string, programId: string): Promise<Program> {
  return apiRequest<Program>(`${scope(workspaceId)}/programs/${encodeURIComponent(programId)}`);
}

export function createProgram(workspaceId: string, body: CreateProgramBody): Promise<Program> {
  return apiRequest<Program>(`${scope(workspaceId)}/programs`, { method: 'POST', body });
}

export function updateProgram(
  workspaceId: string,
  programId: string,
  body: UpdateProgramBody,
): Promise<Program> {
  return apiRequest<Program>(`${scope(workspaceId)}/programs/${encodeURIComponent(programId)}`, {
    method: 'PUT',
    body,
  });
}

/* ---------------------------------------------------------------- Offers */

export async function listOffers(
  workspaceId: string,
  params: OfferListParams = {},
): Promise<Page<Offer>> {
  const response = await apiRequest<SpringPagedResponse<Offer>>(
    `${scope(workspaceId)}/offers${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function getOffer(workspaceId: string, offerId: string): Promise<Offer> {
  return apiRequest<Offer>(`${scope(workspaceId)}/offers/${encodeURIComponent(offerId)}`);
}

export function createOffer(workspaceId: string, body: CreateOfferBody): Promise<Offer> {
  return apiRequest<Offer>(`${scope(workspaceId)}/offers`, { method: 'POST', body });
}

export function updateOffer(
  workspaceId: string,
  offerId: string,
  body: UpdateOfferBody,
): Promise<Offer> {
  return apiRequest<Offer>(`${scope(workspaceId)}/offers/${encodeURIComponent(offerId)}`, {
    method: 'PUT',
    body,
  });
}

/* ---------------------------------------------------------------- Commission rules */

export async function listCommissionRules(
  workspaceId: string,
  offerId: string,
  params: CommissionRuleListParams = {},
): Promise<Page<CommissionRule>> {
  const response = await apiRequest<SpringPagedResponse<CommissionRule>>(
    `${scope(workspaceId)}/offers/${encodeURIComponent(offerId)}/commission-rules${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function getCommissionRule(workspaceId: string, ruleId: string): Promise<CommissionRule> {
  return apiRequest<CommissionRule>(
    `${scope(workspaceId)}/commission-rules/${encodeURIComponent(ruleId)}`,
  );
}

export function createCommissionRule(
  workspaceId: string,
  offerId: string,
  body: UpsertCommissionRuleBody,
): Promise<CommissionRule> {
  return apiRequest<CommissionRule>(
    `${scope(workspaceId)}/offers/${encodeURIComponent(offerId)}/commission-rules`,
    { method: 'POST', body },
  );
}

export function updateCommissionRule(
  workspaceId: string,
  ruleId: string,
  body: UpsertCommissionRuleBody,
): Promise<CommissionRule> {
  return apiRequest<CommissionRule>(
    `${scope(workspaceId)}/commission-rules/${encodeURIComponent(ruleId)}`,
    { method: 'PUT', body },
  );
}

export function archiveCommissionRule(workspaceId: string, ruleId: string): Promise<void> {
  return apiRequest<void>(
    `${scope(workspaceId)}/commission-rules/${encodeURIComponent(ruleId)}/archive`,
    { method: 'POST' },
  );
}
