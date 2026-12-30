import { http, HttpResponse } from 'msw';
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
];
