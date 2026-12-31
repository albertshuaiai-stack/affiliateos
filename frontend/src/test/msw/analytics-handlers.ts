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

interface ExportJob {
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

interface Store {
  freshness: Freshness;
  runs: RefreshRun[];
  settings: Settings;
  nextRun: number;
  exports: ExportJob[];
  exportKeys: Record<string, string>;
  nextExport: number;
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
    exports: [
      {
        exportId: 'exp-1',
        reportType: 'OVERVIEW_TREND',
        params: { dateFrom: '2026-12-01', dateTo: '2026-12-30' },
        status: 'SUCCEEDED',
        rowCount: 120,
        fileSizeBytes: 20480,
        errorCode: null,
        errorMessage: null,
        createdAt: '2026-12-30T10:00:00Z',
        startedAt: '2026-12-30T10:00:01Z',
        finishedAt: '2026-12-30T10:00:05Z',
        expiresAt: '2027-01-06T10:00:05Z',
        downloadedCount: 0,
        requestedBy: 'user-1',
      },
      {
        exportId: 'exp-2',
        reportType: 'CAMPAIGN_PERFORMANCE',
        params: { dateFrom: '2026-12-20', dateTo: '2026-12-29', currency: 'USD' },
        status: 'RUNNING',
        rowCount: null,
        fileSizeBytes: null,
        errorCode: null,
        errorMessage: null,
        createdAt: '2026-12-30T11:00:00Z',
        startedAt: '2026-12-30T11:00:01Z',
        finishedAt: null,
        expiresAt: null,
        downloadedCount: 0,
        requestedBy: 'user-1',
      },
      {
        exportId: 'exp-3',
        reportType: 'OVERVIEW_TREND',
        params: { dateFrom: '2026-11-01', dateTo: '2026-11-30' },
        status: 'FAILED',
        rowCount: null,
        fileSizeBytes: null,
        errorCode: 'ROW_LIMIT_EXCEEDED',
        errorMessage: 'Export row limit exceeded.',
        createdAt: '2026-12-30T09:00:00Z',
        startedAt: '2026-12-30T09:00:01Z',
        finishedAt: '2026-12-30T09:00:09Z',
        expiresAt: null,
        downloadedCount: 0,
        requestedBy: 'user-1',
      },
      {
        exportId: 'exp-4',
        reportType: 'OVERVIEW_TREND',
        params: { dateFrom: '2026-10-01', dateTo: '2026-10-31' },
        status: 'EXPIRED',
        rowCount: 90,
        fileSizeBytes: 10000,
        errorCode: null,
        errorMessage: null,
        createdAt: '2026-12-20T09:00:00Z',
        startedAt: '2026-12-20T09:00:01Z',
        finishedAt: '2026-12-20T09:00:03Z',
        expiresAt: '2026-12-27T09:00:03Z',
        downloadedCount: 0,
        requestedBy: 'user-1',
      },
    ],
    exportKeys: {},
    nextExport: 5,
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

  // ===== 4.10.6 导出（POST 202 / 列表 / 单查 / 下载） =====
  http.post(`${API_BASE}/workspaces/:ws/analytics/exports`, async ({ request }) => {
    const idem = request.headers.get('idempotency-key') ?? '';
    const body = (await request.json().catch(() => ({}))) as {
      reportType?: string;
      params?: { dateFrom?: string; dateTo?: string; currency?: unknown; [key: string]: unknown };
    };
    const bad = () =>
      HttpResponse.json(
        { status: 400, title: 'Bad Request', code: 'INVALID_ANALYTICS_REQUEST' },
        { status: 400 },
      );
    if (idem.length > 128) return bad();
    const reportType = body.reportType ?? '';
    if (!['OVERVIEW_TREND', 'CAMPAIGN_PERFORMANCE'].includes(reportType)) return bad();
    const params = body.params ?? {};
    if (typeof params.dateFrom !== 'string' || typeof params.dateTo !== 'string') return bad();
    if (
      !/^\d{4}-\d{2}-\d{2}$/.test(params.dateFrom) ||
      !/^\d{4}-\d{2}-\d{2}$/.test(params.dateTo)
    ) {
      return bad();
    }
    if (params.dateFrom > params.dateTo) return bad();
    const rangeDays =
      Math.round(
        (Date.parse(`${params.dateTo}T00:00:00Z`) - Date.parse(`${params.dateFrom}T00:00:00Z`)) /
          86_400_000,
      ) + 1;
    if (rangeDays > 366) return bad();
    if (Object.keys(params).some((key) => !['dateFrom', 'dateTo', 'currency'].includes(key))) {
      return bad();
    }
    if (params.currency !== undefined && !/^[A-Z]{3}$/.test(String(params.currency))) return bad();
    // 幂等：同 Idempotency-Key 返回已有 job（202）
    if (idem && store.exportKeys[idem]) {
      const existing = store.exports.find((job) => job.exportId === store.exportKeys[idem]);
      if (existing) {
        return HttpResponse.json(
          { exportId: existing.exportId, status: existing.status },
          { status: 202 },
        );
      }
    }
    const exportId = `exp-${store.nextExport}`;
    store.nextExport += 1;
    const job: ExportJob = {
      exportId,
      reportType,
      params: { ...params },
      status: 'QUEUED',
      rowCount: null,
      fileSizeBytes: null,
      errorCode: null,
      errorMessage: null,
      createdAt: NOW,
      startedAt: null,
      finishedAt: null,
      expiresAt: null,
      downloadedCount: 0,
      requestedBy: 'user-1',
    };
    store.exports = [job, ...store.exports];
    if (idem) store.exportKeys[idem] = exportId;
    return HttpResponse.json({ exportId, status: 'QUEUED' }, { status: 202 });
  }),

  http.get(`${API_BASE}/workspaces/:ws/analytics/exports`, ({ request }) => {
    const url = new URL(request.url);
    const status = url.searchParams.get('status') ?? '';
    const page = Math.max(0, Number(url.searchParams.get('page') ?? '0'));
    const size = Math.max(1, Number(url.searchParams.get('size') ?? '20'));
    const filtered = status ? store.exports.filter((job) => job.status === status) : store.exports;
    const content = filtered.slice(page * size, page * size + size);
    return HttpResponse.json({
      content,
      page,
      size,
      totalElements: filtered.length,
      totalPages: Math.ceil(filtered.length / size),
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/analytics/exports/:exportId/download`, ({ params }) => {
    const job = store.exports.find((item) => item.exportId === params.exportId);
    const problem = (code: string, status = 409) =>
      HttpResponse.json({ status, title: 'Conflict', code }, { status });
    if (!job) return problem('ANALYTICS_EXPORT_NOT_FOUND', 404);
    if (job.status === 'QUEUED' || job.status === 'RUNNING') {
      return problem('ANALYTICS_EXPORT_NOT_READY');
    }
    if (job.status === 'FAILED') return problem('ANALYTICS_EXPORT_FAILED');
    if (job.status === 'EXPIRED') return problem('ANALYTICS_EXPORT_EXPIRED');
    job.downloadedCount += 1;
    const csv =
      '\uFEFF# 本报表为可归因贡献毛利（估算）/贡献利润，不是净利润；未含其他成本。\n' +
      '# reportType=OVERVIEW_TREND; dateFrom=2026-12-01; dateTo=2026-12-30; formulaVersion=v2\n' +
      'metric_date,impressions,cost,formula_version,data_state,flags\n' +
      '2026-12-01,1000,10.000000,v2,FINAL,\n';
    return new HttpResponse(csv, {
      status: 200,
      headers: {
        'Content-Type': 'text/csv; charset=utf-8',
        'Content-Disposition': 'attachment; filename="overview-trend-2026-12-01_2026-12-30.csv"',
        'Cache-Control': 'no-store',
      },
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/analytics/exports/:exportId`, ({ params }) => {
    const job = store.exports.find((item) => item.exportId === params.exportId);
    if (!job) {
      return HttpResponse.json(
        { status: 404, title: 'Not Found', code: 'ANALYTICS_EXPORT_NOT_FOUND' },
        { status: 404 },
      );
    }
    // 手动「刷新状态」：RUNNING 的 job 在单查后变为 SUCCEEDED（模拟 worker 完成）
    if (job.status === 'RUNNING') {
      job.status = 'SUCCEEDED';
      job.rowCount = 33;
      job.fileSizeBytes = 4096;
      job.finishedAt = NOW;
      job.expiresAt = '2027-01-06T12:00:00Z';
    }
    return HttpResponse.json(job);
  }),
];
