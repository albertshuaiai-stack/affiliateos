import { http, HttpResponse } from 'msw';
import type {
  AdGroup,
  Campaign,
  CampaignMapping,
  LaunchTask,
  OfferSummary,
  Placement,
  TrackingLink,
  TrafficSource,
  TrafficSourceAccount,
} from '@/api/campaigns';
import { affiliateStore } from './affiliate-handlers';
import { API_BASE } from './base';

/**
 * 4.4 Campaign（F3）契约测试 fixtures + handlers（形状对齐后端 campaign/web as-built）：
 * - 角色 fixture：ws-1 = OWNER（campaigns:read/manage），ws-2（及其他）= MEMBER（只读，无 campaigns:manage）；
 *   写操作在 ws-2 上返回 403 WORKSPACE_ACCESS_DENIED；traffic-source-accounts 列表需 campaigns:manage。
 * - offer 复用 4.3 的 affiliateStore（offer-1 US Cashback/ACTIVE、offer-2 Yeah Main Offer/PAUSED、offer-3 ARCHIVED）。
 * - 内存 store 让创建/编辑/归档/状态动作可在同一用例中回读；resetCampaignStore() 在 setup.ts afterEach 复位。
 * 仅测试环境使用。
 */
const NOW = '2026-12-30T08:00:00Z';
const UPDATED = '2026-12-30T09:00:00Z';

const TARGET_TYPES = ['NONE', 'ROAS', 'CPA', 'EPC', 'REVENUE', 'CONVERSIONS'];
const PLACEMENT_TYPES = ['SEARCH', 'DISPLAY', 'SOCIAL', 'FEED', 'EMAIL', 'OTHER'];
const TRAFFIC_SOURCE_SEED: Array<[string, string, string]> = [
  ['GOOGLE_ADS', 'Google Ads', 'SEARCH'],
  ['BING_ADS', 'Bing Ads', 'SEARCH'],
  ['META', 'Meta Ads', 'SOCIAL'],
  ['TIKTOK', 'TikTok Ads', 'SOCIAL'],
  ['PINTEREST', 'Pinterest Ads', 'SOCIAL'],
  ['EMAIL', 'Email', 'EMAIL'],
  ['ORGANIC', 'Organic', 'ORGANIC'],
  ['OTHER', 'Other', 'OTHER'],
];

interface CampaignStore {
  trafficSources: TrafficSource[];
  accounts: TrafficSourceAccount[];
  campaigns: Campaign[];
  launchTasks: LaunchTask[];
  trackingLinks: TrackingLink[];
  placements: Placement[];
  mappings: CampaignMapping[];
  tokens: Map<string, string>;
  seq: {
    campaign: number;
    adGroup: number;
    launchTask: number;
    trackingLink: number;
    placement: number;
    account: number;
  };
}

function seed(): CampaignStore {
  const trafficSources: TrafficSource[] = TRAFFIC_SOURCE_SEED.map(([code, name, type], index) => ({
    id: `ts-${index + 1}`,
    code,
    name,
    type,
    status: 'ACTIVE',
  }));
  const accounts: TrafficSourceAccount[] = [
    {
      id: 'tsa-1',
      workspaceId: 'ws-1',
      trafficSource: 'GOOGLE_ADS',
      externalAccountId: '1234567890',
      name: 'Google Ads Main',
      currency: 'USD',
      timezone: 'America/New_York',
      status: 'ACTIVE',
      adsPushEnabled: true,
      tokenVersion: 1,
      lastPushAt: null,
      createdAt: NOW,
      updatedAt: NOW,
    },
    {
      id: 'tsa-2',
      workspaceId: 'ws-1',
      trafficSource: 'GOOGLE_ADS',
      externalAccountId: '9998887770',
      name: 'Google Ads Old',
      currency: 'USD',
      timezone: 'UTC',
      status: 'REVOKED',
      adsPushEnabled: false,
      tokenVersion: 2,
      lastPushAt: null,
      createdAt: NOW,
      updatedAt: NOW,
    },
  ];
  const campaignBase = {
    workspaceId: 'ws-1',
    trafficSourceId: 'ts-1',
    trafficSourceCode: 'GOOGLE_ADS',
    offerId: 'offer-1',
    offerName: 'US Cashback',
    autoTagging: true,
    createdAt: NOW,
    updatedAt: NOW,
  };
  const campaigns: Campaign[] = [
    {
      ...campaignBase,
      id: 'camp-1',
      name: 'US Cashback DRAFT',
      code: 'us-cashback-draft',
      description: 'DRAFT campaign fixture',
      status: 'DRAFT',
      country: 'US',
      language: 'en',
      dailyBudget: 50,
      budgetCurrency: 'USD',
      targetType: 'NONE',
      targetValue: null,
      startDate: '2026-01-05',
      endDate: '2026-01-31',
      tags: ['q1', 'us'],
      adGroups: [
        {
          id: 'ag-1',
          campaignId: 'camp-1',
          name: 'Main',
          status: 'DRAFT',
          createdAt: NOW,
          updatedAt: NOW,
        },
      ],
    },
    {
      ...campaignBase,
      id: 'camp-2',
      name: 'US Cashback ACTIVE',
      code: 'us-cashback-active',
      description: null,
      status: 'ACTIVE',
      country: 'US',
      language: null,
      dailyBudget: 100,
      budgetCurrency: 'USD',
      targetType: 'CPA',
      targetValue: 12.5,
      startDate: '2026-01-01',
      endDate: null,
      tags: ['q1'],
      adGroups: [
        {
          id: 'ag-2',
          campaignId: 'camp-2',
          name: 'Main',
          status: 'ACTIVE',
          createdAt: NOW,
          updatedAt: NOW,
        },
      ],
    },
    {
      ...campaignBase,
      id: 'camp-3',
      name: 'Old Campaign',
      code: 'old-campaign',
      description: null,
      status: 'ARCHIVED',
      country: 'CA',
      language: null,
      dailyBudget: null,
      budgetCurrency: null,
      targetType: 'NONE',
      targetValue: null,
      startDate: null,
      endDate: null,
      tags: [],
      adGroups: [],
    },
  ];
  const launchTasks: LaunchTask[] = [
    {
      id: 'lt-1',
      workspaceId: 'ws-1',
      campaignId: 'camp-1',
      adGroupId: null,
      adId: null,
      trafficSource: 'GOOGLE_ADS',
      trafficSourceAccountId: 'tsa-1',
      action: 'CREATE_CAMPAIGN',
      status: 'QUEUED',
      payload: { action: 'CREATE_CAMPAIGN', campaignId: 'camp-1' },
      payloadDigest: 'digest-fixture-1',
      approvalId: null,
      decisionId: null,
      attempt: 0,
      leaseUntil: null,
      errorCategory: null,
      errorCode: null,
      errorSummary: null,
      startedAt: null,
      finishedAt: null,
      createdAt: NOW,
      updatedAt: NOW,
    },
  ];
  const trackingLinks: TrackingLink[] = [
    {
      id: 'tl-1',
      workspaceId: 'ws-1',
      campaignId: 'camp-1',
      offerId: 'offer-1',
      placementId: null,
      trafficSourceId: null,
      destinationUrl: 'https://bonusarrive.com/us',
      utmSource: 'google',
      utmMedium: 'cpc',
      utmCampaign: 'us',
      utmContent: null,
      utmTerm: null,
      shortCode: 'AbCd234567',
      shortPath: '/api/v1/t/AbCd234567',
      finalUrl: 'https://bonusarrive.com/us?utm_source=google&utm_medium=cpc&utm_campaign=us',
      status: 'ACTIVE',
      createdAt: NOW,
      updatedAt: NOW,
    },
    {
      id: 'tl-2',
      workspaceId: 'ws-1',
      campaignId: 'camp-1',
      offerId: 'offer-1',
      placementId: 'pl-1',
      trafficSourceId: 'ts-1',
      destinationUrl: 'https://bonusarrive.com/us?utm_source=old',
      utmSource: null,
      utmMedium: null,
      utmCampaign: null,
      utmContent: null,
      utmTerm: null,
      shortCode: 'XyZ9876543',
      shortPath: '/api/v1/t/XyZ9876543',
      finalUrl: 'https://bonusarrive.com/us?utm_source=old',
      status: 'DISABLED',
      createdAt: NOW,
      updatedAt: NOW,
    },
  ];
  const placements: Placement[] = [
    {
      id: 'pl-1',
      workspaceId: 'ws-1',
      campaignId: 'camp-1',
      sourceId: 'ts-1',
      sourceCode: 'GOOGLE_ADS',
      name: 'Google Search US',
      placementType: 'SEARCH',
      externalPlacementId: 'PL-1',
      country: 'US',
      status: 'ACTIVE',
      createdAt: NOW,
      updatedAt: NOW,
    },
  ];
  const mappings: CampaignMapping[] = [
    {
      id: 'map-1',
      trafficSource: 'GOOGLE_ADS',
      externalAccountId: '1234567890',
      externalCampaignId: 'GA-CAMP-1',
      externalAdgroupId: 'GA-AG-1',
      externalAdId: null,
      campaignId: 'camp-2',
      adgroupId: 'ag-2',
      adId: null,
      offerId: 'offer-1',
      country: 'US',
      externalStatus: 'ENABLED',
      externalStatusAt: NOW,
      lastSyncedAt: NOW,
      mappingStatus: 'ACTIVE',
      createdAt: NOW,
      updatedAt: NOW,
    },
  ];
  return {
    trafficSources,
    accounts,
    campaigns,
    launchTasks,
    trackingLinks,
    placements,
    mappings,
    tokens: new Map([
      ['tsa-1', 'tok-fixture-1'],
      ['tsa-2', 'tok-fixture-old'],
    ]),
    seq: { campaign: 4, adGroup: 3, launchTask: 2, trackingLink: 3, placement: 2, account: 3 },
  };
}

export const campaignStore: CampaignStore = seed();

export function resetCampaignStore(): void {
  const fresh = seed();
  campaignStore.trafficSources = fresh.trafficSources;
  campaignStore.accounts = fresh.accounts;
  campaignStore.campaigns = fresh.campaigns;
  campaignStore.launchTasks = fresh.launchTasks;
  campaignStore.trackingLinks = fresh.trackingLinks;
  campaignStore.placements = fresh.placements;
  campaignStore.mappings = fresh.mappings;
  campaignStore.tokens = fresh.tokens;
  campaignStore.seq = fresh.seq;
}

function isAuthed(request: Request): boolean {
  const header = request.headers.get('authorization') ?? '';
  return header === 'Bearer access-1' || header === 'Bearer access-2';
}

/** 角色 fixture：ws-1 = OWNER（有 campaigns:manage）；其它 ws（ws-2 = MEMBER）只读。 */
function canManage(ws: string | readonly string[] | undefined): boolean {
  return ws === 'ws-1';
}

function problem(status: number, code: string, detail?: string): Response {
  return HttpResponse.json({ status, title: 'Error', detail, code }, { status });
}

function offerOf(offerId: string) {
  return affiliateStore.offers.find((offer) => offer.id === offerId) ?? null;
}

function offerSummaryOf(offerId: string): OfferSummary | null {
  const offer = offerOf(offerId);
  if (!offer) return null;
  const account = affiliateStore.accounts.find((item) => item.id === offer.networkAccountId);
  return {
    offerId: offer.id,
    name: offer.name,
    externalOfferId: offer.externalOfferId,
    landingUrl: offer.landingUrl,
    trackingUrl: offer.trackingUrl,
    countries: offer.countries,
    status: offer.status,
    networkAccountId: offer.networkAccountId,
    networkCode: account?.networkCode ?? '',
    accountExternalAccountId: account?.externalAccountId ?? null,
  };
}

function findCampaign(campaignId: string): Campaign | undefined {
  return campaignStore.campaigns.find((campaign) => campaign.id === campaignId);
}

function sourceOf(sourceId: string): TrafficSource | undefined {
  return campaignStore.trafficSources.find((source) => source.id === sourceId);
}

const DECIMAL = /^\d+(\.\d{1,6})?$/;
function validAmount(value: unknown): boolean {
  if (typeof value !== 'string' && typeof value !== 'number') return false;
  const text = String(value).trim();
  return DECIMAL.test(text) && Number(text) < 1e12;
}

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
function validDate(value: unknown): boolean {
  return typeof value === 'string' && ISO_DATE.test(value.trim());
}

function validCurrency(value: unknown): value is string {
  return typeof value === 'string' && /^[A-Za-z]{3}$/.test(value.trim());
}

function normalizeTags(
  raw: unknown,
): { ok: true; tags: string[] } | { ok: false; message: string } {
  if (raw === undefined || raw === null) return { ok: true, tags: [] };
  if (!Array.isArray(raw)) return { ok: false, message: 'tags must be a list' };
  const seen = new Set<string>();
  for (const item of raw) {
    if (typeof item !== 'string') return { ok: false, message: 'tag is invalid' };
    const tag = item.trim().toLowerCase();
    if (!/^[a-z0-9_-]{1,40}$/.test(tag))
      return { ok: false, message: 'tag must match ^[a-z0-9_-]{1,40}$' };
    seen.add(tag);
  }
  if (seen.size > 20) return { ok: false, message: 'At most 20 tags are allowed.' };
  return { ok: true, tags: [...seen] };
}

function slugCode(name: string, campaignIdSuffix: number): string {
  let slug = name
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
  if (slug === '') slug = 'campaign';
  if (slug.length > 45) slug = slug.slice(0, 45).replace(/-+$/, '');
  return `${slug}-${String(100000 + campaignIdSuffix).slice(-6)}`;
}

/* ---------------------------------------------------------------- finalUrl（与后端 TrackingLinkView.buildFinalUrl 同算法） */

function buildFinalUrl(
  destinationUrl: string,
  utms: {
    source: string | null;
    medium: string | null;
    campaign: string | null;
    content: string | null;
    term: string | null;
  },
): string {
  let url = destinationUrl;
  const separator = destinationUrl.includes('?')
    ? destinationUrl.endsWith('?') || destinationUrl.endsWith('&')
      ? ''
      : '&'
    : '?';
  const append = (name: string, value: string | null, sep: string) => {
    if (value === null || value.trim() === '') return;
    if (url.includes(`?${name}=`) || url.includes(`&${name}=`)) return;
    url = `${url}${sep}${name}=${value}`;
  };
  append('utm_source', utms.source, separator);
  append('utm_medium', utms.medium, '&');
  append('utm_campaign', utms.campaign, '&');
  append('utm_content', utms.content, '&');
  append('utm_term', utms.term, '&');
  return url;
}

function hostAllowedFor(destinationUrl: string, offerId: string): boolean {
  const offer = offerOf(offerId);
  const allowed = new Set<string>();
  [offer?.landingUrl, offer?.trackingUrl].forEach((url) => {
    if (!url) return;
    try {
      allowed.add(new URL(url).hostname.toLowerCase());
    } catch {
      // ignore
    }
  });
  try {
    const host = new URL(destinationUrl.trim()).hostname.toLowerCase();
    return host !== '' && allowed.has(host);
  } catch {
    return false;
  }
}

function destinationError(destinationUrl: unknown, offerId: string): string | null {
  if (typeof destinationUrl !== 'string' || destinationUrl.trim() === '')
    return 'destinationUrl is required.';
  const trimmed = destinationUrl.trim();
  if (trimmed.length > 2048 || !/^https?:\/\//i.test(trimmed)) {
    return 'destinationUrl must be http(s) and at most 2048 characters';
  }
  const lower = trimmed.toLowerCase();
  if (
    lower.includes('subid=') ||
    lower.includes('sub2id=') ||
    lower.includes('gclid') ||
    lower.includes('irclickid')
  ) {
    return 'destinationUrl must not contain subid, click ids or gclid; those are appended by the tracking template.';
  }
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:')
      return 'destinationUrl must be http(s).';
  } catch {
    return 'destinationUrl is invalid.';
  }
  if (!hostAllowedFor(trimmed, offerId)) {
    return "destinationUrl host must belong to the offer's landing or tracking domain.";
  }
  return null;
}

const UTM = /^[A-Za-z0-9._~-]*$/;
function normalizeUtm(raw: unknown): { ok: true; value: string | null } | { ok: false } {
  if (raw === undefined || raw === null) return { ok: true, value: null };
  if (typeof raw !== 'string') return { ok: false };
  const trimmed = raw.trim();
  if (trimmed === '') return { ok: true, value: null };
  if (trimmed.length > 200 || !UTM.test(trimmed)) return { ok: false };
  return { ok: true, value: trimmed };
}

function digestOf(payload: unknown): string {
  const text = JSON.stringify(payload);
  let hash = 0;
  for (let index = 0; index < text.length; index += 1) {
    hash = (hash * 31 + text.charCodeAt(index)) >>> 0;
  }
  return `d${hash.toString(16).padStart(8, '0')}-${text.length}`;
}

function accountOut(account: TrafficSourceAccount, token?: string): TrafficSourceAccount {
  const copy: TrafficSourceAccount = { ...account };
  if (token !== undefined) copy.token = token;
  else delete copy.token;
  return copy;
}

function transitionAllowed(map: Record<string, string[]>, from: string, to: string): boolean {
  return (map[from] ?? []).includes(to);
}

const AD_GROUP_TRANSITIONS: Record<string, string[]> = {
  DRAFT: ['ARCHIVED'],
  ACTIVE: ['PAUSED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'ARCHIVED'],
  ARCHIVED: [],
};
const TRACKING_LINK_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['DISABLED', 'ARCHIVED'],
  DISABLED: ['ACTIVE', 'ARCHIVED'],
  ARCHIVED: [],
};
const PLACEMENT_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['PAUSED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'ARCHIVED'],
  ARCHIVED: [],
};

interface CampaignBody {
  offerId?: string;
  name?: string;
  code?: string;
  description?: string;
  country?: string;
  language?: string;
  dailyBudget?: string | number;
  budgetCurrency?: string;
  targetType?: string;
  targetValue?: string | number;
  startDate?: string;
  endDate?: string;
  tags?: unknown;
  adGroupName?: string;
  trafficSourceCode?: string;
}

export const campaignHandlers = [
  /* ---------------------------------------------------------------- traffic sources (8, read) */
  http.get(`${API_BASE}/workspaces/:ws/traffic-sources`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    return HttpResponse.json(
      [...campaignStore.trafficSources].sort((left, right) => left.code.localeCompare(right.code)),
    );
  }),

  /* ---------------------------------------------------------------- traffic source accounts */
  http.get(`${API_BASE}/workspaces/:ws/traffic-source-accounts`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    return HttpResponse.json(campaignStore.accounts.map((account) => accountOut(account)));
  }),

  http.post(`${API_BASE}/workspaces/:ws/traffic-source-accounts`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const body = (await request.json()) as {
      trafficSourceCode?: string;
      externalAccountId?: string;
      name?: string;
      currency?: string;
      timezone?: string;
    };
    const code = (body.trafficSourceCode ?? 'GOOGLE_ADS').trim().toUpperCase() || 'GOOGLE_ADS';
    const source = campaignStore.trafficSources.find((item) => item.code === code);
    if (!source) return problem(404, 'TRAFFIC_SOURCE_NOT_FOUND');
    if (source.status !== 'ACTIVE')
      return problem(400, 'VALIDATION_FAILED', 'traffic source is archived.');
    const rawExternal =
      typeof body.externalAccountId === 'string' ? body.externalAccountId.trim() : '';
    if (rawExternal === '')
      return problem(400, 'VALIDATION_FAILED', 'externalAccountId is required');
    const external = code === 'GOOGLE_ADS' ? rawExternal.replace(/-/g, '') : rawExternal;
    if (code === 'GOOGLE_ADS') {
      if (!/^[0-9]{4,33}$/.test(external)) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'Google Ads customer id must be 4-33 digits (dashes are stripped)',
        );
      }
    } else if (!/^[A-Za-z0-9_-]{4,64}$/.test(external)) {
      return problem(400, 'VALIDATION_FAILED', 'externalAccountId is invalid');
    }
    const name = typeof body.name === 'string' ? body.name.trim() : '';
    if (name === '' || name.length > 120)
      return problem(400, 'VALIDATION_FAILED', 'name is invalid');
    if (!validCurrency(body.currency))
      return problem(400, 'VALIDATION_FAILED', 'currency must be an ISO-4217 code');
    const timezone = typeof body.timezone === 'string' ? body.timezone.trim() : '';
    try {
      Intl.DateTimeFormat(undefined, { timeZone: timezone });
    } catch {
      return problem(400, 'VALIDATION_FAILED', 'timezone must be a valid IANA zone');
    }
    if (
      campaignStore.accounts.some(
        (item) => item.trafficSource === code && item.externalAccountId === external,
      )
    ) {
      return problem(409, 'DATA_CONFLICT');
    }
    const id = `tsa-${campaignStore.seq.account++}`;
    const account: TrafficSourceAccount = {
      id,
      workspaceId: 'ws-1',
      trafficSource: code,
      externalAccountId: external,
      name,
      currency: (body.currency as string).trim().toUpperCase(),
      timezone,
      status: 'ACTIVE',
      adsPushEnabled: true,
      tokenVersion: 1,
      lastPushAt: null,
      createdAt: NOW,
      updatedAt: NOW,
    };
    campaignStore.accounts.push(account);
    const token = `tok-${id}-v1`;
    campaignStore.tokens.set(id, token);
    return HttpResponse.json(accountOut(account, token), { status: 201 });
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/traffic-source-accounts/:accountId/rotate-token`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const account = campaignStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'TRAFFIC_SOURCE_ACCOUNT_NOT_FOUND');
      if (account.status !== 'ACTIVE') return problem(409, 'INVALID_TRAFFIC_SOURCE_ACCOUNT_STATE');
      account.tokenVersion += 1;
      account.updatedAt = UPDATED;
      const token = `tok-${account.id}-v${account.tokenVersion}`;
      campaignStore.tokens.set(account.id, token);
      return HttpResponse.json(accountOut(account, token));
    },
  ),

  http.post(
    `${API_BASE}/workspaces/:ws/traffic-source-accounts/:accountId/revoke`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const account = campaignStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'TRAFFIC_SOURCE_ACCOUNT_NOT_FOUND');
      if (account.status !== 'REVOKED') {
        account.status = 'REVOKED';
        account.adsPushEnabled = false;
        account.updatedAt = UPDATED;
        campaignStore.tokens.delete(account.id);
      }
      return HttpResponse.json(accountOut(account));
    },
  ),

  /* ---------------------------------------------------------------- campaigns */
  http.get(`${API_BASE}/workspaces/:ws/campaigns`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const url = new URL(request.url);
    const page = Math.max(0, Number(url.searchParams.get('page') ?? '0') || 0);
    const size = Math.min(100, Math.max(1, Number(url.searchParams.get('size') ?? '20') || 20));
    const offerId = url.searchParams.get('offerId');
    const status = url.searchParams.get('status');
    const country = url.searchParams.get('country');
    const tag = url.searchParams.get('tag');
    const customer = url.searchParams.get('googleAdsCustomerId');
    const includeArchived = url.searchParams.get('includeArchived') === 'true';
    if (includeArchived && !canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    if (
      status &&
      !['DRAFT', 'ACTIVE', 'PAUSED', 'COMPLETED', 'ARCHIVED'].includes(status.toUpperCase())
    ) {
      return problem(400, 'VALIDATION_FAILED', 'status filter is invalid.');
    }
    if (country && !/^[A-Za-z]{2}$/.test(country)) {
      return problem(
        400,
        'VALIDATION_FAILED',
        'country filter must be an ISO 3166-1 alpha-2 code.',
      );
    }
    const tagFilter = tag ? tag.trim().toLowerCase() : null;
    const customerFilter = customer ? customer.trim().replace(/-/g, '') : null;
    const statusFilter = status ? status.toUpperCase() : null;
    const countryFilter = country ? country.toUpperCase() : null;
    const items = campaignStore.campaigns
      .filter((campaign) => (includeArchived ? true : campaign.status !== 'ARCHIVED'))
      .filter((campaign) => !offerId || campaign.offerId === offerId)
      .filter((campaign) => !statusFilter || campaign.status === statusFilter)
      .filter((campaign) => !countryFilter || campaign.country === countryFilter)
      .filter((campaign) => !tagFilter || campaign.tags.includes(tagFilter))
      .filter((campaign) => {
        if (!customerFilter) return true;
        return campaignStore.mappings.some(
          (mapping) =>
            mapping.campaignId === campaign.id && mapping.externalAccountId === customerFilter,
        );
      })
      .sort((left, right) =>
        left.createdAt < right.createdAt
          ? 1
          : left.createdAt > right.createdAt
            ? -1
            : left.id.localeCompare(right.id),
      );
    const content = items.slice(page * size, page * size + size);
    return HttpResponse.json({
      content,
      page,
      size,
      totalElements: items.length,
      totalPages: Math.ceil(items.length / size),
    });
  }),

  http.post(`${API_BASE}/workspaces/:ws/campaigns`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const body = (await request.json()) as CampaignBody;
    const offer = offerOf(body.offerId ?? '');
    if (!offer) return problem(404, 'OFFER_NOT_FOUND');
    if (offer.status === 'ARCHIVED') {
      return problem(
        400,
        'VALIDATION_FAILED',
        'offer is archived and cannot be used for a new campaign.',
      );
    }
    const name = typeof body.name === 'string' ? body.name.trim() : '';
    if (name === '' || name.length > 160)
      return problem(400, 'VALIDATION_FAILED', 'name is required (max 160)');
    const country = typeof body.country === 'string' ? body.country.trim().toUpperCase() : '';
    if (!/^[A-Z]{2}$/.test(country)) {
      return problem(400, 'VALIDATION_FAILED', 'country must be an ISO 3166-1 alpha-2 code.');
    }
    if (offer.countries.length > 0 && !offer.countries.includes(country)) {
      return problem(400, 'VALIDATION_FAILED', "country must be one of the offer's countries.");
    }
    const sourceCode =
      (body.trafficSourceCode ?? 'GOOGLE_ADS').trim().toUpperCase() || 'GOOGLE_ADS';
    const source = campaignStore.trafficSources.find((item) => item.code === sourceCode);
    if (!source) return problem(404, 'TRAFFIC_SOURCE_NOT_FOUND');
    if (source.status !== 'ACTIVE')
      return problem(400, 'VALIDATION_FAILED', 'traffic source is archived.');
    let code = typeof body.code === 'string' ? body.code.trim() : '';
    if (code !== '') {
      if (code.length > 60 || !/^[a-z0-9][a-z0-9_-]*$/.test(code)) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'code must match ^[a-z0-9][a-z0-9_-]*$ and be at most 60 characters',
        );
      }
      if (campaignStore.campaigns.some((item) => item.code === code))
        return problem(409, 'DATA_CONFLICT');
    } else {
      code = slugCode(name, campaignStore.seq.campaign);
      while (campaignStore.campaigns.some((item) => item.code === code)) {
        code = slugCode(name, campaignStore.seq.campaign + 1);
      }
    }
    const description =
      typeof body.description === 'string' && body.description.trim() !== ''
        ? body.description.trim()
        : null;
    if (description && description.length > 2000)
      return problem(400, 'VALIDATION_FAILED', 'description exceeds 2000 characters');
    const language =
      typeof body.language === 'string' && body.language.trim() !== ''
        ? body.language.trim()
        : null;
    if (
      language &&
      (language.length > 10 || !/^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$/.test(language))
    ) {
      return problem(400, 'VALIDATION_FAILED', 'language must be a BCP-47 code');
    }
    const dailyBudget =
      body.dailyBudget === undefined || body.dailyBudget === null || body.dailyBudget === ''
        ? null
        : body.dailyBudget;
    if (dailyBudget !== null && !validAmount(dailyBudget)) {
      return problem(
        400,
        'VALIDATION_FAILED',
        'dailyBudget must be non-negative with at most 6 decimals',
      );
    }
    const budgetCurrency = body.budgetCurrency === undefined ? null : body.budgetCurrency;
    if (budgetCurrency && !validCurrency(budgetCurrency)) {
      return problem(400, 'VALIDATION_FAILED', 'budgetCurrency must be an ISO-4217 code');
    }
    const targetType = (body.targetType ?? 'NONE').trim().toUpperCase() || 'NONE';
    if (!TARGET_TYPES.includes(targetType))
      return problem(400, 'VALIDATION_FAILED', 'targetType is invalid.');
    let targetValue: string | number | null = body.targetValue ?? null;
    if (targetType === 'NONE') {
      if (targetValue !== null && targetValue !== '') {
        return problem(
          400,
          'VALIDATION_FAILED',
          'targetValue must be empty when targetType is NONE',
        );
      }
      targetValue = null;
    } else {
      if (targetValue === null || targetValue === '') {
        return problem(
          400,
          'VALIDATION_FAILED',
          'targetValue is required when targetType is not NONE',
        );
      }
      if (!validAmount(targetValue)) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'targetValue must be non-negative with at most 6 decimals',
        );
      }
    }
    const startDate = body.startDate ? body.startDate.trim() : null;
    const endDate = body.endDate ? body.endDate.trim() : null;
    if (startDate && !validDate(startDate))
      return problem(400, 'VALIDATION_FAILED', 'startDate is invalid.');
    if (endDate && !validDate(endDate))
      return problem(400, 'VALIDATION_FAILED', 'endDate is invalid.');
    if (startDate && endDate && endDate < startDate) {
      return problem(400, 'VALIDATION_FAILED', 'endDate must not be before startDate');
    }
    const tagsResult = normalizeTags(body.tags);
    if (!tagsResult.ok) return problem(400, 'VALIDATION_FAILED', tagsResult.message);
    const groupName = body.adGroupName?.trim() || 'Main';
    if (groupName.length > 160)
      return problem(400, 'VALIDATION_FAILED', 'adGroupName exceeds 160 characters');
    const id = `camp-${campaignStore.seq.campaign}`;
    const agId = `ag-${campaignStore.seq.adGroup}`;
    campaignStore.seq.campaign += 1;
    campaignStore.seq.adGroup += 1;
    const created: Campaign = {
      id,
      workspaceId: 'ws-1',
      trafficSourceId: source.id,
      trafficSourceCode: source.code,
      offerId: offer.id,
      offerName: offer.name,
      name,
      code,
      description,
      status: 'DRAFT',
      country,
      language,
      dailyBudget,
      budgetCurrency: budgetCurrency ? budgetCurrency.trim().toUpperCase() : null,
      targetType,
      targetValue,
      startDate,
      endDate,
      autoTagging: true,
      tags: tagsResult.tags,
      adGroups: [
        {
          id: agId,
          campaignId: id,
          name: groupName,
          status: 'DRAFT',
          createdAt: NOW,
          updatedAt: NOW,
        },
      ],
      createdAt: NOW,
      updatedAt: NOW,
    };
    campaignStore.campaigns.push(created);
    return HttpResponse.json(created, { status: 201 });
  }),

  http.get(`${API_BASE}/workspaces/:ws/campaigns/:campaignId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const campaign = findCampaign(String(params.campaignId));
    if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
    return HttpResponse.json({
      campaign,
      offer: offerSummaryOf(campaign.offerId),
      mappings: campaignStore.mappings
        .filter((mapping) => mapping.campaignId === campaign.id)
        .sort((left, right) => (left.createdAt < right.createdAt ? -1 : 1)),
    });
  }),

  http.put(`${API_BASE}/workspaces/:ws/campaigns/:campaignId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const campaign = findCampaign(String(params.campaignId));
    if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
    if (campaign.status === 'ARCHIVED' || campaign.status === 'COMPLETED') {
      return problem(409, 'INVALID_CAMPAIGN_STATE');
    }
    const body = (await request.json()) as CampaignBody;
    if (body.name !== undefined) {
      const name = body.name.trim();
      if (name === '' || name.length > 160)
        return problem(400, 'VALIDATION_FAILED', 'name is required (max 160)');
      campaign.name = name;
    }
    if (body.description !== undefined) {
      const description = body.description.trim();
      if (description.length > 2000)
        return problem(400, 'VALIDATION_FAILED', 'description exceeds 2000 characters');
      campaign.description = description === '' ? null : description;
    }
    if (body.dailyBudget !== undefined && body.dailyBudget !== null && body.dailyBudget !== '') {
      if (!validAmount(body.dailyBudget)) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'dailyBudget must be non-negative with at most 6 decimals',
        );
      }
      campaign.dailyBudget = body.dailyBudget;
    }
    if (
      body.budgetCurrency !== undefined &&
      body.budgetCurrency !== null &&
      body.budgetCurrency !== ''
    ) {
      if (!validCurrency(body.budgetCurrency))
        return problem(400, 'VALIDATION_FAILED', 'budgetCurrency must be an ISO-4217 code');
      campaign.budgetCurrency = body.budgetCurrency.trim().toUpperCase();
    }
    const nextTargetType =
      body.targetType !== undefined ? body.targetType.trim().toUpperCase() : campaign.targetType;
    if (!TARGET_TYPES.includes(nextTargetType))
      return problem(400, 'VALIDATION_FAILED', 'targetType is invalid.');
    let nextTargetValue: string | number | null = campaign.targetValue;
    if (body.targetValue !== undefined) {
      nextTargetValue = body.targetValue;
    } else if (body.targetType !== undefined && body.targetType !== campaign.targetType) {
      nextTargetValue = null;
    }
    if (nextTargetType === 'NONE') {
      if (nextTargetValue !== null && nextTargetValue !== '') {
        return problem(
          400,
          'VALIDATION_FAILED',
          'targetValue must be empty when targetType is NONE',
        );
      }
      nextTargetValue = null;
    } else {
      if (nextTargetValue === null || nextTargetValue === '') {
        return problem(
          400,
          'VALIDATION_FAILED',
          'targetValue is required when targetType is not NONE',
        );
      }
      if (!validAmount(nextTargetValue)) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'targetValue must be non-negative with at most 6 decimals',
        );
      }
    }
    if (body.startDate !== undefined && body.startDate !== null && body.startDate !== '') {
      if (!validDate(body.startDate))
        return problem(400, 'VALIDATION_FAILED', 'startDate is invalid.');
      campaign.startDate = body.startDate.trim();
    }
    if (body.endDate !== undefined && body.endDate !== null && body.endDate !== '') {
      if (!validDate(body.endDate)) return problem(400, 'VALIDATION_FAILED', 'endDate is invalid.');
      campaign.endDate = body.endDate.trim();
    }
    if (campaign.startDate && campaign.endDate && campaign.endDate < campaign.startDate) {
      return problem(400, 'VALIDATION_FAILED', 'endDate must not be before startDate');
    }
    campaign.targetType = nextTargetType;
    campaign.targetValue = nextTargetValue;
    if (body.tags !== undefined) {
      const tagsResult = normalizeTags(body.tags);
      if (!tagsResult.ok) return problem(400, 'VALIDATION_FAILED', tagsResult.message);
      campaign.tags = tagsResult.tags;
    }
    campaign.updatedAt = UPDATED;
    return HttpResponse.json(campaign);
  }),

  ...(['pause', 'resume', 'complete', 'archive'] as const).map((operation) =>
    http.post(
      `${API_BASE}/workspaces/:ws/campaigns/:campaignId/${operation}`,
      ({ request, params }) => {
        if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
        if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
        const campaign = findCampaign(String(params.campaignId));
        if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
        const from = campaign.status;
        let target: string;
        if (operation === 'pause') {
          if (from !== 'ACTIVE') return problem(409, 'INVALID_CAMPAIGN_STATE');
          target = 'PAUSED';
        } else if (operation === 'resume') {
          if (from !== 'PAUSED') return problem(409, 'INVALID_CAMPAIGN_STATE');
          target = 'ACTIVE';
        } else if (operation === 'complete') {
          if (from !== 'ACTIVE' && from !== 'PAUSED') return problem(409, 'INVALID_CAMPAIGN_STATE');
          target = 'COMPLETED';
        } else {
          if (from === 'ARCHIVED') return problem(409, 'INVALID_CAMPAIGN_STATE');
          target = 'ARCHIVED';
        }
        campaign.status = target;
        campaign.updatedAt = UPDATED;
        return HttpResponse.json(campaign);
      },
    ),
  ),

  /* ---------------------------------------------------------------- ad groups */
  http.get(`${API_BASE}/workspaces/:ws/campaigns/:campaignId/ad-groups`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const campaign = findCampaign(String(params.campaignId));
    if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
    return HttpResponse.json(campaign.adGroups);
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/campaigns/:campaignId/ad-groups`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const campaign = findCampaign(String(params.campaignId));
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      if (campaign.status === 'ARCHIVED') return problem(409, 'INVALID_CAMPAIGN_STATE');
      const body = (await request.json()) as { name?: string };
      const name = typeof body.name === 'string' ? body.name.trim() : '';
      if (name === '' || name.length > 160)
        return problem(400, 'VALIDATION_FAILED', 'name is required (max 160)');
      if (campaign.adGroups.some((group) => group.name === name))
        return problem(409, 'DATA_CONFLICT');
      const created: AdGroup = {
        id: `ag-${campaignStore.seq.adGroup++}`,
        campaignId: campaign.id,
        name,
        status: 'DRAFT',
        createdAt: NOW,
        updatedAt: NOW,
      };
      campaign.adGroups.push(created);
      return HttpResponse.json(created, { status: 201 });
    },
  ),

  http.put(`${API_BASE}/workspaces/:ws/ad-groups/:adGroupId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    let campaign: Campaign | undefined;
    let group: AdGroup | undefined;
    for (const item of campaignStore.campaigns) {
      const found = item.adGroups.find((candidate) => candidate.id === params.adGroupId);
      if (found) {
        campaign = item;
        group = found;
        break;
      }
    }
    if (!campaign || !group) return problem(404, 'AD_GROUP_NOT_FOUND');
    if (group.status === 'ARCHIVED') return problem(409, 'INVALID_AD_GROUP_STATE');
    if (campaign.status === 'ARCHIVED') return problem(409, 'INVALID_CAMPAIGN_STATE');
    const body = (await request.json()) as { name?: string; status?: string };
    let changed = false;
    if (body.name !== undefined && body.name !== null) {
      const name = body.name.trim();
      if (name === '' || name.length > 160)
        return problem(400, 'VALIDATION_FAILED', 'name is required (max 160)');
      if (name !== group.name) {
        if (campaign.adGroups.some((item) => item.id !== group?.id && item.name === name)) {
          return problem(409, 'DATA_CONFLICT');
        }
        group.name = name;
        changed = true;
      }
    }
    if (body.status !== undefined && body.status !== null && body.status.trim() !== '') {
      const next = body.status.trim().toUpperCase();
      if (!['DRAFT', 'ACTIVE', 'PAUSED', 'ARCHIVED'].includes(next)) {
        return problem(400, 'VALIDATION_FAILED', 'status is invalid.');
      }
      if (next !== group.status) {
        if (!transitionAllowed(AD_GROUP_TRANSITIONS, group.status, next)) {
          return problem(409, 'INVALID_AD_GROUP_STATE');
        }
        group.status = next;
        changed = true;
      }
    }
    if (changed) group.updatedAt = UPDATED;
    return HttpResponse.json(group);
  }),

  /* ---------------------------------------------------------------- launch tasks */
  http.get(
    `${API_BASE}/workspaces/:ws/campaigns/:campaignId/launch-tasks`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const campaign = findCampaign(String(params.campaignId));
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      const tasks = campaignStore.launchTasks
        .filter((task) => task.campaignId === campaign.id)
        .sort((left, right) =>
          left.createdAt < right.createdAt
            ? 1
            : left.createdAt > right.createdAt
              ? -1
              : left.id.localeCompare(right.id),
        )
        .slice(0, 100)
        .map((task) => ({ ...task, payload: task.payload }));
      return HttpResponse.json(tasks);
    },
  ),

  http.post(
    `${API_BASE}/workspaces/:ws/campaigns/:campaignId/launch-tasks`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const campaign = findCampaign(String(params.campaignId));
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      const body = (await request.json()) as {
        action?: string;
        trafficSourceAccountId?: string;
        adGroupId?: string | null;
      };
      const action = (body.action ?? '').trim().toUpperCase();
      if (action === '') return problem(400, 'VALIDATION_FAILED', 'action is required.');
      if (action !== 'CREATE_CAMPAIGN') {
        return problem(
          400,
          'VALIDATION_FAILED',
          'action is not supported in Phase A (only CREATE_CAMPAIGN).',
        );
      }
      if (campaign.status !== 'DRAFT') return problem(409, 'INVALID_CAMPAIGN_STATE');
      if (!body.trafficSourceAccountId)
        return problem(400, 'VALIDATION_FAILED', 'trafficSourceAccountId is required.');
      const account = campaignStore.accounts.find(
        (item) => item.id === body.trafficSourceAccountId,
      );
      if (!account) return problem(404, 'TRAFFIC_SOURCE_ACCOUNT_NOT_FOUND');
      if (account.status !== 'ACTIVE')
        return problem(400, 'VALIDATION_FAILED', 'traffic source account is revoked.');
      if (body.adGroupId !== undefined && body.adGroupId !== null) {
        return problem(400, 'VALIDATION_FAILED', 'adGroupId is not applicable to CREATE_CAMPAIGN.');
      }
      const offer = offerOf(campaign.offerId);
      if (!offer) return problem(404, 'OFFER_NOT_FOUND');
      const payload: Record<string, unknown> = {
        action: 'CREATE_CAMPAIGN',
        campaignId: campaign.id,
        campaign: {
          name: campaign.name,
          code: campaign.code,
          country: campaign.country,
          dailyBudget: campaign.dailyBudget,
          budgetCurrency: campaign.budgetCurrency,
          targetType: campaign.targetType,
          targetValue: campaign.targetValue,
          startDate: campaign.startDate,
          endDate: campaign.endDate,
          tags: campaign.tags,
          updatedAt: campaign.updatedAt,
        },
        offer: {
          offerId: offer.id,
          name: offer.name,
          landingUrl: offer.landingUrl,
          trackingUrl: offer.trackingUrl,
        },
        adGroups: campaign.adGroups.map((group) => ({
          id: group.id,
          name: group.name,
          status: group.status,
        })),
        trafficSourceAccountId: account.id,
        externalAccountId: account.externalAccountId,
      };
      const digest = digestOf(payload);
      const conflict = campaignStore.launchTasks.some(
        (task) =>
          task.campaignId === campaign.id &&
          task.action === 'CREATE_CAMPAIGN' &&
          task.payloadDigest === digest &&
          ['QUEUED', 'CLAIMED', 'EXECUTING'].includes(task.status),
      );
      if (conflict)
        return problem(409, 'DATA_CONFLICT', 'The resource conflicts with an existing record.');
      const created: LaunchTask = {
        id: `lt-${campaignStore.seq.launchTask++}`,
        workspaceId: 'ws-1',
        campaignId: campaign.id,
        adGroupId: null,
        adId: null,
        trafficSource: account.trafficSource,
        trafficSourceAccountId: account.id,
        action: 'CREATE_CAMPAIGN',
        status: 'QUEUED',
        payload,
        payloadDigest: digest,
        approvalId: null,
        decisionId: null,
        attempt: 0,
        leaseUntil: null,
        errorCategory: null,
        errorCode: null,
        errorSummary: null,
        startedAt: null,
        finishedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      };
      campaignStore.launchTasks.push(created);
      return HttpResponse.json(created, { status: 201 });
    },
  ),

  /* ---------------------------------------------------------------- tracking links */
  http.get(
    `${API_BASE}/workspaces/:ws/campaigns/:campaignId/tracking-links`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const campaign = findCampaign(String(params.campaignId));
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      return HttpResponse.json(
        campaignStore.trackingLinks
          .filter((link) => link.campaignId === campaign.id)
          .sort((left, right) => (left.createdAt < right.createdAt ? -1 : 1)),
      );
    },
  ),

  http.post(
    `${API_BASE}/workspaces/:ws/campaigns/:campaignId/tracking-links`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const campaign = findCampaign(String(params.campaignId));
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      if (campaign.status === 'ARCHIVED') return problem(409, 'INVALID_CAMPAIGN_STATE');
      const body = (await request.json()) as {
        destinationUrl?: string;
        placementId?: string;
        trafficSourceId?: string;
        utmSource?: string;
        utmMedium?: string;
        utmCampaign?: string;
        utmContent?: string;
        utmTerm?: string;
      };
      const offer = offerOf(campaign.offerId);
      if (!offer) return problem(404, 'OFFER_NOT_FOUND');
      const destError = destinationError(body.destinationUrl, offer.id);
      if (destError) return problem(400, 'VALIDATION_FAILED', destError);
      if (body.placementId) {
        const placement = campaignStore.placements.find((item) => item.id === body.placementId);
        if (!placement || placement.campaignId !== campaign.id)
          return problem(404, 'PLACEMENT_NOT_FOUND');
      }
      if (body.trafficSourceId) {
        if (!sourceOf(body.trafficSourceId)) return problem(404, 'TRAFFIC_SOURCE_NOT_FOUND');
      }
      const utmSource = normalizeUtm(body.utmSource);
      const utmMedium = normalizeUtm(body.utmMedium);
      const utmCampaign = normalizeUtm(body.utmCampaign);
      const utmContent = normalizeUtm(body.utmContent);
      const utmTerm = normalizeUtm(body.utmTerm);
      if (!utmSource.ok || !utmMedium.ok || !utmCampaign.ok || !utmContent.ok || !utmTerm.ok) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'utm is invalid (at most 200 characters of A-Z a-z 0-9 . _ ~ -)',
        );
      }
      const destination = (body.destinationUrl as string).trim();
      const seq = campaignStore.seq.trackingLink++;
      const shortCode = `Camp${String(seq).padStart(6, '0')}`;
      const url = buildFinalUrl(destination, {
        source: utmSource.value,
        medium: utmMedium.value,
        campaign: utmCampaign.value,
        content: utmContent.value,
        term: utmTerm.value,
      });
      const created: TrackingLink = {
        id: `tl-${seq}`,
        workspaceId: 'ws-1',
        campaignId: campaign.id,
        offerId: campaign.offerId,
        placementId: body.placementId ?? null,
        trafficSourceId: body.trafficSourceId ?? null,
        destinationUrl: destination,
        utmSource: utmSource.value,
        utmMedium: utmMedium.value,
        utmCampaign: utmCampaign.value,
        utmContent: utmContent.value,
        utmTerm: utmTerm.value,
        shortCode,
        shortPath: `/api/v1/t/${shortCode}`,
        finalUrl: url,
        status: 'ACTIVE',
        createdAt: NOW,
        updatedAt: NOW,
      };
      campaignStore.trackingLinks.push(created);
      return HttpResponse.json(created, { status: 201 });
    },
  ),

  http.put(`${API_BASE}/workspaces/:ws/tracking-links/:linkId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const link = campaignStore.trackingLinks.find((item) => item.id === params.linkId);
    if (!link) return problem(404, 'TRACKING_LINK_NOT_FOUND');
    if (link.status === 'ARCHIVED') return problem(409, 'INVALID_TRACKING_LINK_STATE');
    const body = (await request.json()) as {
      destinationUrl?: string;
      utmSource?: string;
      utmMedium?: string;
      utmCampaign?: string;
      utmContent?: string;
      utmTerm?: string;
      status?: string;
    };
    const campaign = findCampaign(link.campaignId);
    if (body.destinationUrl !== undefined && body.destinationUrl !== null) {
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      const destError = destinationError(body.destinationUrl, campaign.offerId);
      if (destError) return problem(400, 'VALIDATION_FAILED', destError);
      link.destinationUrl = body.destinationUrl.trim();
    }
    for (const [key, raw] of [
      ['utmSource', body.utmSource],
      ['utmMedium', body.utmMedium],
      ['utmCampaign', body.utmCampaign],
      ['utmContent', body.utmContent],
      ['utmTerm', body.utmTerm],
    ] as const) {
      if (raw === undefined) continue;
      const normalized = normalizeUtm(raw);
      if (!normalized.ok) {
        return problem(
          400,
          'VALIDATION_FAILED',
          `${key} is invalid (at most 200 characters of A-Z a-z 0-9 . _ ~ -)`,
        );
      }
      link[key] = normalized.value;
    }
    if (body.status !== undefined && body.status !== null && body.status.trim() !== '') {
      const next = body.status.trim().toUpperCase();
      if (!['ACTIVE', 'DISABLED', 'ARCHIVED'].includes(next)) {
        return problem(400, 'VALIDATION_FAILED', 'status is invalid.');
      }
      if (next !== link.status) {
        if (!transitionAllowed(TRACKING_LINK_TRANSITIONS, link.status, next)) {
          return problem(409, 'INVALID_TRACKING_LINK_STATE');
        }
        link.status = next;
      }
    }
    link.finalUrl = buildFinalUrl(link.destinationUrl, {
      source: link.utmSource,
      medium: link.utmMedium,
      campaign: link.utmCampaign,
      content: link.utmContent,
      term: link.utmTerm,
    });
    link.updatedAt = UPDATED;
    return HttpResponse.json(link);
  }),

  /* ---------------------------------------------------------------- placements */
  http.get(`${API_BASE}/workspaces/:ws/campaigns/:campaignId/placements`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const campaign = findCampaign(String(params.campaignId));
    if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
    return HttpResponse.json(
      campaignStore.placements
        .filter((placement) => placement.campaignId === campaign.id)
        .sort((left, right) => (left.createdAt < right.createdAt ? -1 : 1)),
    );
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/campaigns/:campaignId/placements`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const campaign = findCampaign(String(params.campaignId));
      if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
      if (campaign.status === 'ARCHIVED') return problem(409, 'INVALID_CAMPAIGN_STATE');
      const body = (await request.json()) as {
        sourceId?: string;
        name?: string;
        placementType?: string;
        externalPlacementId?: string;
        country?: string;
      };
      const source = body.sourceId ? sourceOf(body.sourceId) : undefined;
      if (!source) return problem(404, 'TRAFFIC_SOURCE_NOT_FOUND');
      if (source.status !== 'ACTIVE')
        return problem(400, 'VALIDATION_FAILED', 'traffic source is archived.');
      const name = typeof body.name === 'string' ? body.name.trim() : '';
      if (name === '' || name.length > 160)
        return problem(400, 'VALIDATION_FAILED', 'name is required (max 160)');
      const placementType = (body.placementType ?? '').trim().toUpperCase();
      if (!PLACEMENT_TYPES.includes(placementType))
        return problem(400, 'VALIDATION_FAILED', 'placementType is invalid.');
      const external = body.externalPlacementId?.trim() || null;
      if (external && external.length > 255)
        return problem(400, 'VALIDATION_FAILED', 'externalPlacementId exceeds 255 characters');
      const countryRaw = body.country?.trim() || '';
      if (countryRaw !== '' && !/^[A-Za-z]{2}$/.test(countryRaw)) {
        return problem(400, 'VALIDATION_FAILED', 'country must be an ISO 3166-1 alpha-2 code');
      }
      if (
        campaignStore.placements.some(
          (item) => item.campaignId === campaign.id && item.name === name,
        )
      ) {
        return problem(409, 'DATA_CONFLICT');
      }
      const created: Placement = {
        id: `pl-${campaignStore.seq.placement++}`,
        workspaceId: 'ws-1',
        campaignId: campaign.id,
        sourceId: source.id,
        sourceCode: source.code,
        name,
        placementType,
        externalPlacementId: external,
        country: countryRaw === '' ? null : countryRaw.toUpperCase(),
        status: 'ACTIVE',
        createdAt: NOW,
        updatedAt: NOW,
      };
      campaignStore.placements.push(created);
      return HttpResponse.json(created, { status: 201 });
    },
  ),

  http.put(`${API_BASE}/workspaces/:ws/placements/:placementId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!canManage(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const placement = campaignStore.placements.find((item) => item.id === params.placementId);
    if (!placement) return problem(404, 'PLACEMENT_NOT_FOUND');
    if (placement.status === 'ARCHIVED') return problem(409, 'INVALID_PLACEMENT_STATE');
    const campaign = findCampaign(placement.campaignId);
    if (!campaign) return problem(404, 'CAMPAIGN_NOT_FOUND');
    if (campaign.status === 'ARCHIVED') return problem(409, 'INVALID_CAMPAIGN_STATE');
    const body = (await request.json()) as {
      name?: string;
      externalPlacementId?: string;
      country?: string;
      status?: string;
    };
    if (body.name !== undefined && body.name !== null) {
      const name = body.name.trim();
      if (name === '' || name.length > 160)
        return problem(400, 'VALIDATION_FAILED', 'name is required (max 160)');
      if (name !== placement.name) {
        if (
          campaignStore.placements.some(
            (item) =>
              item.id !== placement.id &&
              item.campaignId === placement.campaignId &&
              item.name === name,
          )
        ) {
          return problem(409, 'DATA_CONFLICT');
        }
        placement.name = name;
      }
    }
    if (body.externalPlacementId !== undefined && body.externalPlacementId !== null) {
      const external = body.externalPlacementId.trim();
      if (external.length > 255)
        return problem(400, 'VALIDATION_FAILED', 'externalPlacementId exceeds 255 characters');
      placement.externalPlacementId = external === '' ? null : external;
    }
    if (body.country !== undefined && body.country !== null) {
      const countryRaw = body.country.trim();
      if (countryRaw !== '' && !/^[A-Za-z]{2}$/.test(countryRaw)) {
        return problem(400, 'VALIDATION_FAILED', 'country must be an ISO 3166-1 alpha-2 code');
      }
      placement.country = countryRaw === '' ? null : countryRaw.toUpperCase();
    }
    if (body.status !== undefined && body.status !== null && body.status.trim() !== '') {
      const next = body.status.trim().toUpperCase();
      if (!['ACTIVE', 'PAUSED', 'ARCHIVED'].includes(next)) {
        return problem(400, 'VALIDATION_FAILED', 'status is invalid.');
      }
      if (next !== placement.status) {
        if (!transitionAllowed(PLACEMENT_TRANSITIONS, placement.status, next)) {
          return problem(409, 'INVALID_PLACEMENT_STATE');
        }
        placement.status = next;
      }
    }
    placement.updatedAt = UPDATED;
    return HttpResponse.json(placement);
  }),
];
