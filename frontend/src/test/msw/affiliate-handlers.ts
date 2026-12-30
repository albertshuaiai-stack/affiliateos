import { http, HttpResponse } from 'msw';
import type {
  AffiliateNetwork,
  CommissionRule,
  NetworkAccount,
  Offer,
  Program,
} from '@/api/affiliate';
import { API_BASE } from './base';

/**
 * 4.3 Affiliate 契约测试 fixtures + handlers（F2）：
 * - 形状对齐后端 DTO（affiliate/web，as-built）；
 * - 用内存 store 让「创建/编辑/归档/写凭证」能在同一测试里体现到后续读取（更接近真实后端行为）；
 * - `resetAffiliateStore()` 在每个用例后复位（setup.ts afterEach）。
 * 仅测试环境使用；生产构建不包含（MSW 只在 Vitest setup 中启动）。
 */
const NOW = '2026-12-30T08:00:00Z';
const UPDATED = '2026-12-30T09:00:00Z';

interface StoredCredential {
  credentialVersion: number;
  updatedAt: string;
}

interface AffiliateStore {
  networks: AffiliateNetwork[];
  accounts: NetworkAccount[];
  programs: Program[];
  offers: Offer[];
  rules: CommissionRule[];
  credentials: Map<string, StoredCredential>;
  seq: { account: number; program: number; offer: number; rule: number };
}

function seed(): AffiliateStore {
  return {
    networks: [
      {
        id: 'net-1',
        code: 'BONUSARRIVE',
        name: 'BonusArrive',
        websiteUrl: 'https://bonusarrive.com',
        defaultCurrency: 'USD',
        status: 'ACTIVE',
      },
      {
        id: 'net-2',
        code: 'YEAHPROMOS',
        name: 'Yeahpromos',
        websiteUrl: 'https://yeahpromos.com',
        defaultCurrency: 'USD',
        status: 'ACTIVE',
      },
      {
        id: 'net-3',
        code: 'PARTNERBOOST',
        name: 'PartnerBoost',
        websiteUrl: null,
        defaultCurrency: null,
        status: 'ARCHIVED',
      },
    ],
    accounts: [
      {
        id: 'acc-1',
        networkId: 'net-1',
        networkCode: 'BONUSARRIVE',
        label: 'bonus-main',
        externalAccountId: '1234567890',
        status: 'ACTIVE',
        credentialStatus: 'CONFIGURED',
        syncStatus: 'OK',
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
        id: 'acc-2',
        networkId: 'net-2',
        networkCode: 'YEAHPROMOS',
        label: 'yeah-main',
        externalAccountId: null,
        status: 'DISABLED',
        credentialStatus: 'NOT_CONFIGURED',
        syncStatus: 'NEVER_SYNCED',
        createdAt: NOW,
        updatedAt: NOW,
      },
    ],
    programs: [
      {
        id: 'prog-1',
        workspaceId: 'ws-1',
        networkAccountId: 'acc-1',
        networkCode: 'BONUSARRIVE',
        externalProgramId: 'P-100',
        name: 'BonusArrive US',
        advertiserName: 'BonusArrive',
        programUrl: 'https://bonusarrive.com/us',
        status: 'ACTIVE',
        source: 'MANUAL',
        lastSyncedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
        id: 'prog-2',
        workspaceId: 'ws-1',
        networkAccountId: 'acc-2',
        networkCode: 'YEAHPROMOS',
        externalProgramId: null,
        name: 'Yeahpromos Main',
        advertiserName: null,
        programUrl: null,
        status: 'PAUSED',
        source: 'MANUAL',
        lastSyncedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
        id: 'prog-3',
        workspaceId: 'ws-1',
        networkAccountId: 'acc-1',
        networkCode: 'BONUSARRIVE',
        externalProgramId: 'P-OLD',
        name: 'Old Program',
        advertiserName: null,
        programUrl: null,
        status: 'ARCHIVED',
        source: 'MANUAL',
        lastSyncedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
    ],
    offers: [
      {
        id: 'offer-1',
        programId: 'prog-1',
        networkAccountId: 'acc-1',
        externalOfferId: 'OFF-1',
        name: 'US Cashback',
        description: 'US cashback offer',
        landingUrl: 'https://bonusarrive.com/us',
        trackingUrl: 'https://bonusarrive.com/track?aff=1',
        termsUrl: null,
        countries: ['US', 'CA'],
        category: 'cashback',
        currency: 'USD',
        status: 'ACTIVE',
        source: 'MANUAL',
        lastSyncedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
        id: 'offer-2',
        programId: 'prog-2',
        networkAccountId: 'acc-2',
        externalOfferId: null,
        name: 'Yeah Main Offer',
        description: null,
        landingUrl: 'https://yeahpromos.com/offer',
        trackingUrl: 'https://yeahpromos.com/track?aff=1',
        termsUrl: null,
        countries: [],
        category: null,
        currency: null,
        status: 'PAUSED',
        source: 'MANUAL',
        lastSyncedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
        id: 'offer-3',
        programId: 'prog-1',
        networkAccountId: 'acc-1',
        externalOfferId: null,
        name: 'Archived Offer',
        description: null,
        landingUrl: 'https://bonusarrive.com/old',
        trackingUrl: 'https://bonusarrive.com/old-track',
        termsUrl: null,
        countries: [],
        category: null,
        currency: 'USD',
        status: 'ARCHIVED',
        source: 'MANUAL',
        lastSyncedAt: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
    ],
    rules: [
      {
        id: 'rule-1',
        offerId: 'offer-1',
        ruleType: 'PERCENTAGE',
        rate: 12.5,
        currency: 'USD',
        effectiveFrom: '2026-01-01',
        effectiveTo: '2026-01-31',
        status: 'ACTIVE',
        version: 1,
        source: 'MANUAL',
        externalRuleId: null,
        tiers: [],
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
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
        createdAt: NOW,
        updatedAt: NOW,
      },
      {
        id: 'rule-3',
        offerId: 'offer-1',
        ruleType: 'FIXED_AMOUNT',
        rate: 25,
        currency: 'USD',
        effectiveFrom: '2025-01-01',
        effectiveTo: '2025-12-31',
        status: 'ARCHIVED',
        version: 1,
        source: 'MANUAL',
        externalRuleId: null,
        tiers: [],
        createdAt: NOW,
        updatedAt: NOW,
      },
    ],
    credentials: new Map([['acc-1', { credentialVersion: 1, updatedAt: NOW }]]),
    seq: { account: 3, program: 4, offer: 4, rule: 4 },
  };
}

export const affiliateStore: AffiliateStore = seed();

export function resetAffiliateStore(): void {
  const fresh = seed();
  affiliateStore.networks = fresh.networks;
  affiliateStore.accounts = fresh.accounts;
  affiliateStore.programs = fresh.programs;
  affiliateStore.offers = fresh.offers;
  affiliateStore.rules = fresh.rules;
  affiliateStore.credentials = fresh.credentials;
  affiliateStore.seq = fresh.seq;
}

function isAuthed(request: Request): boolean {
  const header = request.headers.get('authorization') ?? '';
  return header === 'Bearer access-1' || header === 'Bearer access-2';
}

function problem(status: number, code: string, detail?: string): Response {
  return HttpResponse.json({ status, title: 'Error', detail, code }, { status });
}

function pageOf<T>(items: T[], url: URL) {
  const page = Math.max(0, Number(url.searchParams.get('page') ?? '0') || 0);
  const size = Math.min(100, Math.max(1, Number(url.searchParams.get('size') ?? '20') || 20));
  const content = items.slice(page * size, page * size + size);
  return {
    content,
    page,
    size,
    totalElements: items.length,
    totalPages: Math.ceil(items.length / size),
  };
}

function withCredential(account: NetworkAccount): NetworkAccount {
  return {
    ...account,
    credentialStatus: affiliateStore.credentials.has(account.id) ? 'CONFIGURED' : 'NOT_CONFIGURED',
  };
}

const ACCOUNT_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['DISABLED'],
  DISABLED: ['ACTIVE'],
};
const PROGRAM_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['PAUSED', 'ENDED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'ENDED', 'ARCHIVED'],
  ENDED: ['ARCHIVED'],
  ARCHIVED: [],
};
const OFFER_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['PAUSED', 'EXPIRED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'EXPIRED', 'ARCHIVED'],
  EXPIRED: ['ARCHIVED'],
  ARCHIVED: [],
};
const RULE_TYPES = ['PERCENTAGE', 'FIXED_AMOUNT', 'TIERED_PERCENTAGE'];

function toTierInputs(rawTiers: unknown): CommissionRule['tiers'] {
  if (!Array.isArray(rawTiers)) return [];
  return rawTiers.map((raw, index) => {
    const tier = raw as {
      tierOrder?: number;
      fromAmount?: string | number;
      toAmount?: string | number | null;
      rate?: string | number;
    };
    return {
      tierOrder: typeof tier.tierOrder === 'number' ? tier.tierOrder : index,
      fromAmount: tier.fromAmount ?? '0',
      toAmount: tier.toAmount ?? null,
      rate: tier.rate ?? '0',
    };
  });
}

function overlaps(
  from: string,
  to: string | null | undefined,
  otherFrom: string,
  otherTo: string | null | undefined,
): boolean {
  const aEnd = to ?? '9999-12-31';
  const bEnd = otherTo ?? '9999-12-31';
  return from <= bEnd && otherFrom <= aEnd;
}

interface RuleBody {
  ruleType?: string;
  rate?: string | number | null;
  currency?: string;
  effectiveFrom?: string;
  effectiveTo?: string | null;
  tiers?: unknown;
}

function validateRuleBody(body: RuleBody): string | null {
  if (!body.ruleType || !RULE_TYPES.includes(body.ruleType)) return 'ruleType is invalid';
  if (!body.currency || !/^[A-Za-z]{3}$/.test(body.currency)) return 'currency is invalid';
  if (!body.effectiveFrom || !/^\d{4}-\d{2}-\d{2}$/.test(body.effectiveFrom))
    return 'effectiveFrom invalid';
  if (body.effectiveTo && body.effectiveTo < body.effectiveFrom)
    return 'effectiveTo before effectiveFrom';
  if (body.ruleType === 'TIERED_PERCENTAGE') {
    if (!Array.isArray(body.tiers) || body.tiers.length === 0) return 'tiers required';
  } else if (body.rate === undefined || body.rate === null || body.rate === '') {
    return 'rate required';
  }
  return null;
}

export const affiliateHandlers = [
  /* ---------------- networks ---------------- */
  http.get(`${API_BASE}/workspaces/:ws/affiliate-networks`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const url = new URL(request.url);
    const status = url.searchParams.get('status');
    const items = affiliateStore.networks
      .filter((network) => !status || network.status === status)
      .sort((left, right) => left.code.localeCompare(right.code));
    return HttpResponse.json(items);
  }),

  /* ---------------- network accounts ---------------- */
  http.get(`${API_BASE}/workspaces/:ws/network-accounts`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const url = new URL(request.url);
    const networkId = url.searchParams.get('networkId');
    const status = url.searchParams.get('status');
    const items = affiliateStore.accounts
      .filter((account) => !networkId || account.networkId === networkId)
      .filter((account) => !status || account.status === status)
      .map(withCredential);
    return HttpResponse.json(pageOf(items, url));
  }),

  http.post(`${API_BASE}/workspaces/:ws/network-accounts`, async ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const body = (await request.json()) as {
      networkId?: string;
      label?: string;
      externalAccountId?: string;
    };
    if (!body.networkId || !body.label || body.label.trim() === '') {
      return problem(400, 'VALIDATION_FAILED', 'networkId and label are required');
    }
    const network = affiliateStore.networks.find((item) => item.id === body.networkId);
    if (!network) return problem(404, 'AFFILIATE_NETWORK_NOT_FOUND');
    if (network.status !== 'ACTIVE') return problem(409, 'INVALID_AFFILIATE_STATE');
    const created: NetworkAccount = {
      id: `acc-${affiliateStore.seq.account++}`,
      networkId: network.id,
      networkCode: network.code,
      label: body.label.trim(),
      externalAccountId: body.externalAccountId?.trim() || null,
      status: 'ACTIVE',
      credentialStatus: 'NOT_CONFIGURED',
      syncStatus: 'NEVER_SYNCED',
      createdAt: NOW,
      updatedAt: NOW,
    };
    affiliateStore.accounts.push(created);
    return HttpResponse.json(withCredential(created), { status: 201 });
  }),

  http.get(`${API_BASE}/workspaces/:ws/network-accounts/:accountId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const account = affiliateStore.accounts.find((item) => item.id === params.accountId);
    if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
    return HttpResponse.json(withCredential(account));
  }),

  http.put(
    `${API_BASE}/workspaces/:ws/network-accounts/:accountId/credentials`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const account = affiliateStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      const body = (await request.json()) as { credentials?: Record<string, unknown> };
      const credentials = body.credentials;
      if (
        !credentials ||
        typeof credentials !== 'object' ||
        Object.keys(credentials).length === 0
      ) {
        return problem(
          400,
          'VALIDATION_FAILED',
          'credentials payload must be a non-empty JSON object',
        );
      }
      const previous = affiliateStore.credentials.get(account.id);
      const next: StoredCredential = {
        credentialVersion: previous ? previous.credentialVersion + 1 : 1,
        updatedAt: UPDATED,
      };
      affiliateStore.credentials.set(account.id, next);
      return HttpResponse.json({
        credentialStatus: 'CONFIGURED',
        credentialVersion: next.credentialVersion,
        updatedAt: next.updatedAt,
      });
    },
  ),

  http.delete(
    `${API_BASE}/workspaces/:ws/network-accounts/:accountId/credentials`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const account = affiliateStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      affiliateStore.credentials.delete(account.id);
      return new HttpResponse(null, { status: 204 });
    },
  ),

  http.put(
    `${API_BASE}/workspaces/:ws/network-accounts/:accountId`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const account = affiliateStore.accounts.find((item) => item.id === params.accountId);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      const body = (await request.json()) as {
        label?: string;
        externalAccountId?: string;
        status?: string;
      };
      if (body.label !== undefined && body.label.trim() === '') {
        return problem(400, 'VALIDATION_FAILED', 'label cannot be blank');
      }
      if (body.status !== undefined && body.status !== account.status) {
        if (!(ACCOUNT_TRANSITIONS[account.status] ?? []).includes(body.status)) {
          return problem(409, 'INVALID_AFFILIATE_STATE');
        }
        account.status = body.status;
      }
      if (body.label !== undefined) account.label = body.label.trim();
      if (body.externalAccountId !== undefined) {
        account.externalAccountId = body.externalAccountId.trim() || null;
      }
      account.updatedAt = UPDATED;
      return HttpResponse.json(withCredential(account));
    },
  ),

  /* ---------------- programs ---------------- */
  http.get(`${API_BASE}/workspaces/:ws/programs`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const url = new URL(request.url);
    const networkAccountId = url.searchParams.get('networkAccountId');
    const status = url.searchParams.get('status');
    const includeArchived = url.searchParams.get('includeArchived') === 'true';
    const items = affiliateStore.programs
      .filter((program) => includeArchived || program.status !== 'ARCHIVED')
      .filter((program) => !networkAccountId || program.networkAccountId === networkAccountId)
      .filter((program) => !status || program.status === status);
    return HttpResponse.json(pageOf(items, url));
  }),

  http.post(`${API_BASE}/workspaces/:ws/programs`, async ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const body = (await request.json()) as {
      networkAccountId?: string;
      name?: string;
      externalProgramId?: string;
      advertiserName?: string;
      programUrl?: string;
    };
    if (!body.networkAccountId || !body.name || body.name.trim() === '') {
      return problem(400, 'VALIDATION_FAILED', 'networkAccountId and name are required');
    }
    const account = affiliateStore.accounts.find((item) => item.id === body.networkAccountId);
    if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
    if (account.status !== 'ACTIVE') return problem(409, 'INVALID_AFFILIATE_STATE');
    const created: Program = {
      id: `prog-${affiliateStore.seq.program++}`,
      workspaceId: 'ws-1',
      networkAccountId: account.id,
      networkCode: account.networkCode,
      externalProgramId: body.externalProgramId?.trim() || null,
      name: body.name.trim(),
      advertiserName: body.advertiserName?.trim() || null,
      programUrl: body.programUrl?.trim() || null,
      status: 'ACTIVE',
      source: 'MANUAL',
      lastSyncedAt: null,
      createdAt: NOW,
      updatedAt: NOW,
    };
    affiliateStore.programs.push(created);
    return HttpResponse.json(created, { status: 201 });
  }),

  http.get(`${API_BASE}/workspaces/:ws/programs/:programId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const program = affiliateStore.programs.find((item) => item.id === params.programId);
    if (!program) return problem(404, 'PROGRAM_NOT_FOUND');
    return HttpResponse.json(program);
  }),

  http.put(`${API_BASE}/workspaces/:ws/programs/:programId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const program = affiliateStore.programs.find((item) => item.id === params.programId);
    if (!program) return problem(404, 'PROGRAM_NOT_FOUND');
    const body = (await request.json()) as {
      name?: string;
      advertiserName?: string;
      programUrl?: string;
      status?: string;
    };
    if (body.name !== undefined && body.name.trim() === '') {
      return problem(400, 'VALIDATION_FAILED', 'name cannot be blank');
    }
    if (body.status !== undefined && body.status !== program.status) {
      if (!(PROGRAM_TRANSITIONS[program.status] ?? []).includes(body.status)) {
        return problem(409, 'INVALID_AFFILIATE_STATE');
      }
      program.status = body.status;
    }
    if (body.name !== undefined) program.name = body.name.trim();
    if (body.advertiserName !== undefined)
      program.advertiserName = body.advertiserName.trim() || null;
    if (body.programUrl !== undefined) program.programUrl = body.programUrl.trim() || null;
    program.updatedAt = UPDATED;
    return HttpResponse.json(program);
  }),

  /* ---------------- offers ---------------- */
  http.get(`${API_BASE}/workspaces/:ws/offers`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const url = new URL(request.url);
    const programId = url.searchParams.get('programId');
    const status = url.searchParams.get('status');
    const includeArchived = url.searchParams.get('includeArchived') === 'true';
    const items = affiliateStore.offers
      .filter((offer) => includeArchived || offer.status !== 'ARCHIVED')
      .filter((offer) => !programId || offer.programId === programId)
      .filter((offer) => !status || offer.status === status);
    return HttpResponse.json(pageOf(items, url));
  }),

  http.post(`${API_BASE}/workspaces/:ws/offers`, async ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const body = (await request.json()) as {
      programId?: string;
      name?: string;
      externalOfferId?: string;
      description?: string;
      landingUrl?: string;
      trackingUrl?: string;
      termsUrl?: string;
      countries?: string[];
      category?: string;
      currency?: string;
    };
    if (!body.programId || !body.name || !body.landingUrl || !body.trackingUrl) {
      return problem(
        400,
        'VALIDATION_FAILED',
        'programId, name, landingUrl and trackingUrl are required',
      );
    }
    const program = affiliateStore.programs.find((item) => item.id === body.programId);
    if (!program) return problem(404, 'PROGRAM_NOT_FOUND');
    if (program.status === 'ARCHIVED') return problem(409, 'INVALID_AFFILIATE_STATE');
    const account = affiliateStore.accounts.find((item) => item.id === program.networkAccountId);
    if (account && account.status !== 'ACTIVE') return problem(409, 'INVALID_AFFILIATE_STATE');
    const created: Offer = {
      id: `offer-${affiliateStore.seq.offer++}`,
      programId: program.id,
      networkAccountId: program.networkAccountId,
      externalOfferId: body.externalOfferId?.trim() || null,
      name: body.name.trim(),
      description: body.description?.trim() || null,
      landingUrl: body.landingUrl.trim(),
      trackingUrl: body.trackingUrl.trim(),
      termsUrl: body.termsUrl?.trim() || null,
      countries: body.countries ?? [],
      category: body.category?.trim() || null,
      currency: body.currency?.trim() || null,
      status: 'ACTIVE',
      source: 'MANUAL',
      lastSyncedAt: null,
      createdAt: NOW,
      updatedAt: NOW,
    };
    affiliateStore.offers.push(created);
    return HttpResponse.json(created, { status: 201 });
  }),

  http.get(`${API_BASE}/workspaces/:ws/offers/:offerId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const offer = affiliateStore.offers.find((item) => item.id === params.offerId);
    if (!offer) return problem(404, 'OFFER_NOT_FOUND');
    return HttpResponse.json(offer);
  }),

  http.put(`${API_BASE}/workspaces/:ws/offers/:offerId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const offer = affiliateStore.offers.find((item) => item.id === params.offerId);
    if (!offer) return problem(404, 'OFFER_NOT_FOUND');
    const body = (await request.json()) as {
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
    };
    if (body.status !== undefined && body.status !== offer.status) {
      if (!(OFFER_TRANSITIONS[offer.status] ?? []).includes(body.status)) {
        return problem(409, 'INVALID_AFFILIATE_STATE');
      }
      offer.status = body.status;
    }
    if (body.name !== undefined) {
      if (body.name.trim() === '') return problem(400, 'VALIDATION_FAILED', 'name cannot be blank');
      offer.name = body.name.trim();
    }
    if (body.externalOfferId !== undefined)
      offer.externalOfferId = body.externalOfferId.trim() || null;
    if (body.description !== undefined) offer.description = body.description.trim() || null;
    if (body.landingUrl !== undefined) offer.landingUrl = body.landingUrl.trim();
    if (body.trackingUrl !== undefined) offer.trackingUrl = body.trackingUrl.trim();
    if (body.termsUrl !== undefined) offer.termsUrl = body.termsUrl.trim() || null;
    if (body.countries !== undefined) offer.countries = body.countries;
    if (body.category !== undefined) offer.category = body.category.trim() || null;
    if (body.currency !== undefined) offer.currency = body.currency.trim().toUpperCase() || null;
    offer.updatedAt = UPDATED;
    return HttpResponse.json(offer);
  }),

  /* ---------------- commission rules ---------------- */
  http.get(`${API_BASE}/workspaces/:ws/offers/:offerId/commission-rules`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!affiliateStore.offers.some((offer) => offer.id === params.offerId)) {
      return problem(404, 'OFFER_NOT_FOUND');
    }
    const url = new URL(request.url);
    const includeArchived = url.searchParams.get('includeArchived') === 'true';
    const items = affiliateStore.rules
      .filter((rule) => rule.offerId === params.offerId)
      .filter((rule) => includeArchived || rule.status !== 'ARCHIVED');
    return HttpResponse.json(pageOf(items, url));
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/offers/:offerId/commission-rules`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const offer = affiliateStore.offers.find((item) => item.id === params.offerId);
      if (!offer) return problem(404, 'OFFER_NOT_FOUND');
      if (offer.status === 'ARCHIVED') return problem(409, 'INVALID_AFFILIATE_STATE');
      const body = (await request.json()) as RuleBody;
      const invalid = validateRuleBody(body);
      if (invalid) return problem(400, 'VALIDATION_FAILED', invalid);
      const effectiveFrom = body.effectiveFrom as string;
      const effectiveTo = body.effectiveTo ?? null;
      const ruleType = body.ruleType as string;
      const currency = (body.currency as string).toUpperCase();
      const conflicting = affiliateStore.rules
        .filter((rule) => rule.offerId === offer.id && rule.status === 'ACTIVE')
        .some((rule) => overlaps(effectiveFrom, effectiveTo, rule.effectiveFrom, rule.effectiveTo));
      if (conflicting) return problem(409, 'COMMISSION_RULE_OVERLAP');
      const created: CommissionRule = {
        id: `rule-${affiliateStore.seq.rule++}`,
        offerId: offer.id,
        ruleType,
        rate: ruleType === 'TIERED_PERCENTAGE' ? null : (body.rate ?? null),
        currency,
        effectiveFrom,
        effectiveTo,
        status: 'ACTIVE',
        version: 1,
        source: 'MANUAL',
        externalRuleId: null,
        tiers: ruleType === 'TIERED_PERCENTAGE' ? toTierInputs(body.tiers) : [],
        createdAt: NOW,
        updatedAt: NOW,
      };
      affiliateStore.rules.push(created);
      return HttpResponse.json(created, { status: 201 });
    },
  ),

  http.get(`${API_BASE}/workspaces/:ws/commission-rules/:ruleId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const rule = affiliateStore.rules.find((item) => item.id === params.ruleId);
    if (!rule) return problem(404, 'COMMISSION_RULE_NOT_FOUND');
    return HttpResponse.json(rule);
  }),

  http.put(`${API_BASE}/workspaces/:ws/commission-rules/:ruleId`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    const rule = affiliateStore.rules.find((item) => item.id === params.ruleId);
    if (!rule) return problem(404, 'COMMISSION_RULE_NOT_FOUND');
    if (rule.status === 'ARCHIVED') return problem(409, 'INVALID_AFFILIATE_STATE');
    const body = (await request.json()) as RuleBody;
    const invalid = validateRuleBody(body);
    if (invalid) return problem(400, 'VALIDATION_FAILED', invalid);
    const effectiveFrom = body.effectiveFrom as string;
    const effectiveTo = body.effectiveTo ?? null;
    const conflicting = affiliateStore.rules
      .filter(
        (item) => item.offerId === rule.offerId && item.status === 'ACTIVE' && item.id !== rule.id,
      )
      .some((item) => overlaps(effectiveFrom, effectiveTo, item.effectiveFrom, item.effectiveTo));
    if (conflicting) return problem(409, 'COMMISSION_RULE_OVERLAP');
    const ruleType = body.ruleType as string;
    rule.ruleType = ruleType;
    rule.rate = ruleType === 'TIERED_PERCENTAGE' ? null : (body.rate ?? null);
    rule.currency = (body.currency as string).toUpperCase();
    rule.effectiveFrom = effectiveFrom;
    rule.effectiveTo = effectiveTo;
    rule.tiers = ruleType === 'TIERED_PERCENTAGE' ? toTierInputs(body.tiers) : [];
    rule.version += 1;
    rule.updatedAt = UPDATED;
    return HttpResponse.json(rule);
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/commission-rules/:ruleId/archive`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      const rule = affiliateStore.rules.find((item) => item.id === params.ruleId);
      if (!rule) return problem(404, 'COMMISSION_RULE_NOT_FOUND');
      if (rule.status === 'ARCHIVED') return problem(409, 'INVALID_AFFILIATE_STATE');
      rule.status = 'ARCHIVED';
      rule.updatedAt = UPDATED;
      return new HttpResponse(null, { status: 204 });
    },
  ),
];
