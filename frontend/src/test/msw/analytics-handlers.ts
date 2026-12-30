import { http, HttpResponse } from 'msw';
import type { AnalyticsKpis, AnalyticsTotals } from '@/api/analytics';
import { API_BASE } from './base';

/**
 * 4.10 Analytics（已落地 4.10.1/4.10.2）契约夹具：
 * GET data-freshness / GET refresh-runs / GET refresh-runs/{id} / POST refresh（同步 200）/ GET,PUT settings。
 * 形状对齐 backend analytics/web 的 record（RefreshRunResponse / FreshnessResponse / ReportingSettingsResponse）。
 */
const NOW = '2026-12-30T09:00:00Z';

interface SourceFreshness {
  lastSuccessAt: string | null;
  maxMetricDate: string | null;
  lagSeconds: number | null;
  stale: boolean;
}

interface RefreshRun {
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

interface Freshness {
  cost: SourceFreshness;
  conversion: SourceFreshness;
  revenue: SourceFreshness;
  lastRefreshRunId: string | null;
  overallStale: boolean;
}

interface Settings {
  workspaceId: string;
  displayTimezone: string;
  weekStart: number;
  updatedBy: string | null;
  updatedAt: string | null;
}

interface Store {
  freshness: Freshness;
  runs: RefreshRun[];
  settings: Settings;
  nextRun: number;
}

function initialStore(): Store {
  return {
    freshness: {
      cost: {
        lastSuccessAt: '2026-12-30T09:00:00Z',
        maxMetricDate: '2026-12-29',
        lagSeconds: 1800,
        stale: false,
      },
      conversion: {
        lastSuccessAt: '2026-12-30T09:05:00Z',
        maxMetricDate: '2026-12-29',
        lagSeconds: 900,
        stale: true,
      },
      revenue: {
        lastSuccessAt: '2026-12-30T09:10:00Z',
        maxMetricDate: '2026-12-28',
        lagSeconds: 5400,
        stale: true,
      },
      lastRefreshRunId: 'run-2',
      overallStale: true,
    },
    runs: [
      {
        refreshRunId: 'run-2',
        workspaceId: 'ws-1',
        triggerType: 'MANUAL',
        sourceScope: 'ALL',
        windowFrom: '2026-12-20',
        windowTo: '2026-12-29',
        status: 'PARTIAL',
        formulaVersion: 'v2',
        daysTotal: 10,
        daysSucceeded: 9,
        daysFailed: 1,
        rowsWritten: 1234,
        errorSummary: '1 day failed: 2026-12-24',
        startedAt: '2026-12-30T09:00:00Z',
        finishedAt: '2026-12-30T09:00:05Z',
        createdAt: '2026-12-30T09:00:00Z',
      },
      {
        refreshRunId: 'run-1',
        workspaceId: 'ws-1',
        triggerType: 'MANUAL',
        sourceScope: 'ALL',
        windowFrom: '2026-12-10',
        windowTo: '2026-12-19',
        status: 'SUCCEEDED',
        formulaVersion: 'v2',
        daysTotal: 10,
        daysSucceeded: 10,
        daysFailed: 0,
        rowsWritten: 1200,
        errorSummary: null,
        startedAt: '2026-12-29T09:00:00Z',
        finishedAt: '2026-12-29T09:00:04Z',
        createdAt: '2026-12-29T09:00:00Z',
      },
    ],
    settings: {
      workspaceId: 'ws-1',
      displayTimezone: 'Asia/Shanghai',
      weekStart: 1,
      updatedBy: 'user-1',
      updatedAt: '2026-12-30T08:00:00Z',
    },
    nextRun: 3,
  };
}

let store = initialStore();

export function resetAnalyticsStore(): void {
  store = initialStore();
}

// ===== 4.10.4 报表夹具（形状对齐 AnalyticsReportViews；金额/比率为字符串或 null） =====
const DISCLOSURE =
  '本报表为可归因贡献毛利（估算）/贡献利润，不是净利润；未含其他成本（内容、工具/软件、人工、退款/税、其他渠道投放等）。';

const USD_TOTALS: AnalyticsTotals = {
  impressions: 120000,
  clicks: 2400,
  cost: '160.000000',
  conversions: { approved: 9, pending: 2, rejected: 1, reversed: 0 },
  commission: {
    approved: '335.840000',
    pending: '19.200000',
    rejected: '4.800000',
    reversed: '0.000000',
  },
  unmatched: { conversions: 2, commission: '6.000000' },
};
/** FX_MISSING（汇率缺失）→ normalized 缺失 → EPC/ROAS/ROI/贡献毛利为 null（不显示 0 充数）。 */
const USD_KPIS: AnalyticsKpis = {
  ctr: '0.020000',
  cvr: '0.003750',
  cpa: '17.777778',
  epc: null,
  roas: null,
  roi: null,
  contributionMargin: null,
};

const CNY_TOTALS: AnalyticsTotals = {
  impressions: 50000,
  clicks: 800,
  cost: '1000.000000',
  conversions: { approved: 3, pending: 0, rejected: 0, reversed: 0 },
  commission: {
    approved: '720.000000',
    pending: '0.000000',
    rejected: '0.000000',
    reversed: '0.000000',
  },
  unmatched: { conversions: 1, commission: '0.000000' },
};
const CNY_KPIS: AnalyticsKpis = {
  ctr: '0.016000',
  cvr: '0.003750',
  cpa: '333.333333',
  epc: '0.900000',
  roas: '0.720000',
  roi: '-0.280000',
  contributionMargin: '-280.000000',
};

const BUCKETS = [
  { currency: 'USD', totals: USD_TOTALS, kpis: USD_KPIS },
  { currency: 'CNY', totals: CNY_TOTALS, kpis: CNY_KPIS },
];

const EMPTY_TOTALS: AnalyticsTotals = {
  impressions: 0,
  clicks: 0,
  cost: '0.000000',
  conversions: { approved: 0, pending: 0, rejected: 0, reversed: 0 },
  commission: {
    approved: '0.000000',
    pending: '0.000000',
    rejected: '0.000000',
    reversed: '0.000000',
  },
  unmatched: { conversions: 0, commission: '0.000000' },
};
const EMPTY_KPIS: AnalyticsKpis = {
  ctr: null,
  cvr: null,
  cpa: null,
  epc: null,
  roas: null,
  roi: null,
  contributionMargin: null,
};

interface PerformanceRowFixture {
  key: { id: string | null; label: string | null; type: string | null };
  currency: string;
  measures: AnalyticsTotals;
  kpis: AnalyticsKpis;
}

const PERFORMANCE_ROWS: Record<string, PerformanceRowFixture[]> = {
  campaign: [
    {
      key: { id: 'camp-1', label: 'US Cashback DRAFT', type: 'campaign' },
      currency: 'USD',
      measures: USD_TOTALS,
      kpis: USD_KPIS,
    },
    {
      key: { id: 'camp-2', label: 'UK Offer', type: 'campaign' },
      currency: 'CNY',
      measures: CNY_TOTALS,
      kpis: CNY_KPIS,
    },
  ],
  offer: [
    {
      key: { id: 'offer-1', label: 'US Cashback', type: 'offer' },
      currency: 'USD',
      measures: USD_TOTALS,
      kpis: USD_KPIS,
    },
  ],
  channel: [
    {
      key: { id: 'GOOGLE_ADS', label: 'Google Ads', type: 'channel' },
      currency: 'USD',
      measures: USD_TOTALS,
      kpis: USD_KPIS,
    },
  ],
  content: [
    {
      key: { id: null, label: '（未关联内容）', type: 'content' },
      currency: 'USD',
      measures: USD_TOTALS,
      kpis: USD_KPIS,
    },
  ],
};

/** 后端 sortBy 白名单（与 AnalyticsReportService.SORT_FIELDS 一致；默认 cost；NULL 排最后）。 */
const SORT_KEYS = [
  'cost',
  'clicks',
  'impressions',
  'conversions_approved',
  'conversions_pending',
  'commission_approved',
  'commission_pending',
  'roas',
  'epc',
  'cpa',
  'cvr',
  'ctr',
  'contributionMargin',
];

function perfSortValue(row: PerformanceRowFixture, sortBy: string): number | null {
  const measures = row.measures;
  const kpis = row.kpis;
  const num = (value: string | null): number | null =>
    value === null || value === '' ? null : Number(value);
  switch (sortBy) {
    case 'cost':
      return num(measures.cost);
    case 'clicks':
      return measures.clicks;
    case 'impressions':
      return measures.impressions;
    case 'conversions_approved':
      return measures.conversions.approved;
    case 'conversions_pending':
      return measures.conversions.pending;
    case 'commission_approved':
      return num(measures.commission.approved);
    case 'commission_pending':
      return num(measures.commission.pending);
    case 'roas':
      return num(kpis.roas);
    case 'epc':
      return num(kpis.epc);
    case 'cpa':
      return num(kpis.cpa);
    case 'cvr':
      return num(kpis.cvr);
    case 'ctr':
      return num(kpis.ctr);
    default:
      return num(kpis.contributionMargin);
  }
}

function sortRows(
  rows: PerformanceRowFixture[],
  sortBy: string,
  desc: boolean,
): PerformanceRowFixture[] {
  return [...rows].sort((left, right) => {
    const a = perfSortValue(left, sortBy);
    const b = perfSortValue(right, sortBy);
    if (a === null && b === null) return 0;
    if (a === null) return 1; // NULL 排最后（后端 compareNullable）
    if (b === null) return -1;
    return desc ? b - a : a - b;
  });
}

function reportMeta(
  currency: string | null,
  dateFrom: string,
  dateTo: string,
  flags: string[],
  dataState: string,
) {
  return {
    dateFrom,
    dateTo,
    currency,
    generatedAt: NOW,
    freshness: {
      lastRefreshRunId: 'run-2',
      lastSuccessAt: '2026-12-30T09:00:00Z',
      maxMetricDate: '2026-12-29',
    },
    formulaVersion: 'v2',
    timezoneNote: '指标日按账户时区；数据状态按 UTC 与最近 92 天判定',
    dataState,
    flags,
    disclosure: DISCLOSURE,
  };
}

const VALID_TIMEZONE = /^[A-Za-z_]+(?:\/[A-Za-z0-9_+-]+)*$/;

export const analyticsHandlers = [
  http.get(`${API_BASE}/workspaces/:ws/analytics/data-freshness`, () =>
    HttpResponse.json(store.freshness),
  ),

  http.get(`${API_BASE}/workspaces/:ws/analytics/refresh-runs`, ({ request }) => {
    const url = new URL(request.url);
    const status = url.searchParams.get('status') ?? '';
    const page = Number(url.searchParams.get('page') ?? '0');
    const size = Number(url.searchParams.get('size') ?? '20');
    const filtered = status ? store.runs.filter((run) => run.status === status) : store.runs;
    const content = filtered.slice(page * size, page * size + size);
    return HttpResponse.json({
      content,
      page,
      size,
      totalElements: filtered.length,
      totalPages: Math.max(1, Math.ceil(filtered.length / size)),
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/analytics/refresh-runs/:runId`, ({ params }) => {
    const run = store.runs.find((item) => item.refreshRunId === params.runId);
    if (!run) {
      return HttpResponse.json(
        { status: 404, title: 'Not Found', code: 'ANALYTICS_REFRESH_RUN_NOT_FOUND' },
        { status: 404 },
      );
    }
    return HttpResponse.json(run);
  }),

  http.post(`${API_BASE}/workspaces/:ws/analytics/refresh`, async ({ params, request }) => {
    const text = await request.text();
    const body = (text ? JSON.parse(text) : {}) as { windowFrom?: string; windowTo?: string };
    if (body.windowFrom && body.windowTo && body.windowFrom > body.windowTo) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    const workspaceId = String(params.ws);
    const runId = `run-${store.nextRun}`;
    store.nextRun += 1;
    const run: RefreshRun = {
      refreshRunId: runId,
      workspaceId,
      triggerType: 'MANUAL',
      sourceScope: 'ALL',
      windowFrom: body.windowFrom ?? '2026-12-01',
      windowTo: body.windowTo ?? '2026-12-29',
      status: 'SUCCEEDED',
      formulaVersion: 'v2',
      daysTotal: 10,
      daysSucceeded: 10,
      daysFailed: 0,
      rowsWritten: 120,
      errorSummary: null,
      startedAt: NOW,
      finishedAt: NOW,
      createdAt: NOW,
    };
    store.runs = [run, ...store.runs];
    store.freshness = {
      cost: { lastSuccessAt: NOW, maxMetricDate: '2026-12-29', lagSeconds: 0, stale: false },
      conversion: { lastSuccessAt: NOW, maxMetricDate: '2026-12-29', lagSeconds: 0, stale: false },
      revenue: { lastSuccessAt: NOW, maxMetricDate: '2026-12-29', lagSeconds: 0, stale: false },
      lastRefreshRunId: runId,
      overallStale: false,
    };
    return HttpResponse.json({ refreshRunId: runId, status: 'SUCCEEDED' });
  }),

  http.get(`${API_BASE}/workspaces/:ws/analytics/settings`, () =>
    HttpResponse.json(store.settings),
  ),

  http.put(`${API_BASE}/workspaces/:ws/analytics/settings`, async ({ request }) => {
    const body = (await request.json()) as { displayTimezone?: string; weekStart?: number };
    if (body.displayTimezone !== undefined && !VALID_TIMEZONE.test(body.displayTimezone)) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    if (body.weekStart !== undefined && (body.weekStart < 1 || body.weekStart > 7)) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    store.settings = {
      ...store.settings,
      displayTimezone: body.displayTimezone ?? store.settings.displayTimezone,
      weekStart: body.weekStart ?? store.settings.weekStart,
      updatedBy: 'user-1',
      updatedAt: NOW,
    };
    return HttpResponse.json(store.settings);
  }),

  // ===== 4.10.4 查询层：overview / performance =====
  http.get(`${API_BASE}/workspaces/:ws/analytics/overview`, ({ request }) => {
    const url = new URL(request.url);
    const dateFrom = url.searchParams.get('dateFrom');
    const dateTo = url.searchParams.get('dateTo');
    const currency = url.searchParams.get('currency');
    if (dateFrom && dateTo && dateFrom > dateTo) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    const emptyRange = Boolean(dateFrom && dateFrom < '2026-01-01');
    const meta = reportMeta(
      currency,
      dateFrom ?? '2026-12-01',
      dateTo ?? '2026-12-30',
      emptyRange ? [] : ['FX_MISSING'],
      emptyRange ? 'UNKNOWN' : 'PROVISIONAL',
    );
    if (emptyRange) {
      return HttpResponse.json({
        meta,
        totals: currency ? EMPTY_TOTALS : null,
        kpis: currency ? EMPTY_KPIS : null,
        byCurrency: [],
      });
    }
    if (currency) {
      const matched = BUCKETS.find((bucket) => bucket.currency === currency);
      return HttpResponse.json({
        meta,
        totals: matched ? matched.totals : EMPTY_TOTALS,
        kpis: matched ? matched.kpis : EMPTY_KPIS,
        byCurrency: matched ? [matched] : [],
      });
    }
    return HttpResponse.json({ meta, totals: null, kpis: null, byCurrency: BUCKETS });
  }),

  http.get(`${API_BASE}/workspaces/:ws/analytics/performance`, ({ request }) => {
    const url = new URL(request.url);
    const groupBy = url.searchParams.get('groupBy') ?? '';
    const dateFrom = url.searchParams.get('dateFrom');
    const dateTo = url.searchParams.get('dateTo');
    const currency = url.searchParams.get('currency');
    const page = Math.max(0, Number(url.searchParams.get('page') ?? '0'));
    const size = Math.max(1, Number(url.searchParams.get('size') ?? '20'));
    const rawSortBy = url.searchParams.get('sortBy');
    const sortBy = rawSortBy && rawSortBy.trim() !== '' ? rawSortBy.trim() : 'cost';
    const desc = (url.searchParams.get('desc') ?? 'true') !== 'false';
    if (!SORT_KEYS.includes(sortBy)) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    if (!['campaign', 'offer', 'channel', 'content'].includes(groupBy)) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    if (dateFrom && dateTo && dateFrom > dateTo) {
      return HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    }
    const emptyRange = Boolean(dateFrom && dateFrom < '2026-01-01');
    const allRows = emptyRange ? [] : (PERFORMANCE_ROWS[groupBy] ?? []);
    const filtered = currency ? allRows.filter((row) => row.currency === currency) : allRows;
    const sorted = sortRows(filtered, sortBy, desc);
    const content = sorted.slice(page * size, page * size + size);
    const meta = reportMeta(
      currency,
      dateFrom ?? '2026-12-01',
      dateTo ?? '2026-12-30',
      sorted.length > 0 ? ['FX_MISSING'] : [],
      sorted.length > 0 ? 'PROVISIONAL' : 'UNKNOWN',
    );
    return HttpResponse.json({
      meta,
      rows: content,
      page,
      size,
      totalElements: sorted.length,
      totalPages: Math.ceil(sorted.length / size),
    });
  }),
];
