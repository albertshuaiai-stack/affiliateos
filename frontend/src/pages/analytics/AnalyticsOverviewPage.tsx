import { useEffect, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useParams } from 'react-router';
import {
  getAnalyticsFreshness,
  getAnalyticsOverview,
  getReportingSettings,
  listRefreshRuns,
  requestAnalyticsRefresh,
  updateReportingSettings,
  type AnalyticsFreshness,
  type RefreshRun,
  type ReportingSettings,
} from '@/api/analytics';
import { MetricGrid, ReportDisclosure, ReportMetaBar } from '@/features/analytics/report';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { useToast } from '@/components/feedback/Toast';
import { Badge, type BadgeVariant } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TableWrapper,
} from '@/components/ui/table';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';
import { useAnalyticsTimeZone } from '@/features/analytics/timezone';
import { timeZoneOptions } from '@/i18n/timezone';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useUrlQuery } from '@/lib/url-state';
import { Pagination } from '@/components/Pagination';

type TFn = (key: MessageKey, params?: Record<string, string | number>) => string;

const SOURCES = [
  { key: 'cost', labelKey: 'analytics.overview.source.cost' },
  { key: 'conversion', labelKey: 'analytics.overview.source.conversion' },
  { key: 'revenue', labelKey: 'analytics.overview.source.revenue' },
] as const;

const WEEK_DAY_KEYS: MessageKey[] = [
  'analytics.weekday.mon',
  'analytics.weekday.tue',
  'analytics.weekday.wed',
  'analytics.weekday.thu',
  'analytics.weekday.fri',
  'analytics.weekday.sat',
  'analytics.weekday.sun',
];

function lagText(seconds: number | null, t: TFn): string {
  if (seconds === null || seconds === undefined) return '—';
  if (seconds < 60) return t('analytics.overview.lag.seconds', { n: seconds });
  if (seconds < 3600) return t('analytics.overview.lag.minutes', { n: Math.round(seconds / 60) });
  if (seconds < 86400) {
    return t('analytics.overview.lag.hours', { n: (seconds / 3600).toFixed(1) });
  }
  return t('analytics.overview.lag.days', { n: (seconds / 86400).toFixed(1) });
}

function runBadgeVariant(status: string): BadgeVariant {
  switch (status) {
    case 'SUCCEEDED':
      return 'success';
    case 'PARTIAL':
      return 'warning';
    case 'FAILED':
      return 'danger';
    case 'RUNNING':
    case 'QUEUED':
      return 'info';
    default:
      return 'outline';
  }
}

function refreshErrorText(error: unknown, t: TFn): string {
  if (isApiError(error)) {
    if (error.status === 409 || error.code === 'ANALYTICS_REFRESH_IN_PROGRESS') {
      return t('analytics.overview.manual.errRunning');
    }
    if (error.status === 400) {
      return t('analytics.overview.manual.errWindow');
    }
    return error.message;
  }
  return t('analytics.overview.manual.errFailed');
}

/** 数据新鲜度卡（GET /data-freshness）：三源新鲜度 + 整体状态 + 最近刷新。 */
function FreshnessCard({ ws }: { ws: string }) {
  const { t } = useI18n();
  const query = useQuery({
    queryKey: queryKeys.analytics.freshness(ws),
    queryFn: () => getAnalyticsFreshness(ws),
  });
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.overview.freshness.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.overview.freshness.desc')}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {query.isPending ? (
          <PageSkeleton label={t('analytics.overview.freshness.loading')} rows={2} />
        ) : null}
        {query.isError ? (
          <ErrorState
            message={
              isApiError(query.error)
                ? query.error.message
                : t('analytics.overview.freshness.loadFailed')
            }
            code={isApiError(query.error) ? query.error.code : undefined}
            onRetry={() => void query.refetch()}
          />
        ) : null}
        {query.data ? <FreshnessBody data={query.data} /> : null}
      </CardContent>
    </Card>
  );
}

function FreshnessBody({ data }: { data: AnalyticsFreshness }) {
  const { t } = useI18n();
  const timeZone = useAnalyticsTimeZone();
  return (
    <>
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <span className="text-muted-foreground">{t('analytics.overview.overallStatus')}</span>
        <Badge variant={data.overallStale ? 'warning' : 'success'}>
          {data.overallStale
            ? t('analytics.overview.needsRefresh')
            : t('analytics.overview.dataFresh')}
        </Badge>
      </div>
      <TableWrapper>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>{t('analytics.overview.col.source')}</TableHead>
              <TableHead>{t('analytics.overview.col.lastSuccess')}</TableHead>
              <TableHead>{t('analytics.overview.col.maxMetricDate')}</TableHead>
              <TableHead>{t('analytics.overview.col.lag')}</TableHead>
              <TableHead>{t('analytics.overview.col.status')}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {SOURCES.map((source) => {
              const state = data[source.key];
              return (
                <TableRow key={source.key}>
                  <TableCell>{t(source.labelKey)}</TableCell>
                  <TableCell>{formatDateTime(state.lastSuccessAt, { timeZone })}</TableCell>
                  <TableCell>{state.maxMetricDate ?? '—'}</TableCell>
                  <TableCell>{lagText(state.lagSeconds, t)}</TableCell>
                  <TableCell>
                    {state.lastSuccessAt === null ? (
                      <Badge variant="secondary">
                        {t('analytics.overview.status.notRefreshed')}
                      </Badge>
                    ) : state.stale ? (
                      <Badge variant="warning">{t('analytics.overview.status.stale')}</Badge>
                    ) : (
                      <Badge variant="success">{t('analytics.overview.status.fresh')}</Badge>
                    )}
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </TableWrapper>
    </>
  );
}

/** 手动刷新卡（POST /refresh；Phase A 同步返回 200；409 已有刷新在执行）。 */
function ManualRefreshCard({ ws }: { ws: string }) {
  const { t, locale } = useI18n();
  const canManage = useCan('analytics:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [windowFrom, setWindowFrom] = useState('');
  const [windowTo, setWindowTo] = useState('');
  const [refreshError, setRefreshError] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: () =>
      requestAnalyticsRefresh(ws, {
        windowFrom: windowFrom || undefined,
        windowTo: windowTo || undefined,
      }),
    onSuccess: async (result) => {
      setRefreshError(null);
      toast.success(
        result.status === 'SUCCEEDED'
          ? t('analytics.overview.manual.refreshCompleted')
          : t('analytics.overview.manual.refreshEnded', {
              status: statusLabel(result.status, locale),
            }),
      );
      // 刷新后一并重取新鲜度、刷新记录、指标卡（概览）等 analytics 命名空间数据（手动刷新，不轮询）
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.all(ws) });
    },
    onError: (error) => {
      setRefreshError(refreshErrorText(error, t));
    },
  });

  if (!canManage) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('analytics.overview.manual.title')}</h2>
          </CardTitle>
          <CardDescription>{t('analytics.overview.manual.descReadOnly')}</CardDescription>
        </CardHeader>
        <CardContent>
          <p className="text-sm text-muted-foreground">{t('analytics.overview.manual.readOnly')}</p>
        </CardContent>
      </Card>
    );
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.overview.manual.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.overview.manual.desc')}</CardDescription>
      </CardHeader>
      <CardContent>
        <form
          className="flex flex-wrap items-end gap-3"
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            setRefreshError(null);
            mutation.mutate();
          }}
        >
          <div className="space-y-1.5">
            <Label htmlFor="analytics-window-from">
              {t('analytics.overview.manual.windowFrom')}
            </Label>
            <Input
              id="analytics-window-from"
              type="date"
              value={windowFrom}
              onChange={(event) => setWindowFrom(event.target.value)}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="analytics-window-to">{t('analytics.overview.manual.windowTo')}</Label>
            <Input
              id="analytics-window-to"
              type="date"
              value={windowTo}
              onChange={(event) => setWindowTo(event.target.value)}
            />
          </div>
          <Button type="submit" loading={mutation.isPending}>
            {t('analytics.overview.manual.refreshNow')}
          </Button>
        </form>
        {refreshError ? (
          <p role="alert" className="mt-3 text-sm text-destructive">
            {refreshError}
          </p>
        ) : null}
        <p className="mt-3 text-xs text-muted-foreground">
          {t('analytics.overview.manual.footnote')}
        </p>
      </CardContent>
    </Card>
  );
}

/** 刷新记录卡（GET /refresh-runs，Spring 分页）。 */
function RefreshRunsCard({ ws }: { ws: string }) {
  const { t, locale } = useI18n();
  const timeZone = useAnalyticsTimeZone();
  const canManage = useCan('analytics:manage');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(10);
  const query = useQuery({
    queryKey: queryKeys.analytics.refreshRuns(ws, { page, size }),
    queryFn: () => listRefreshRuns(ws, { page, size }),
  });
  const runs: RefreshRun[] = query.data?.items ?? [];
  const total = query.data?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.overview.runs.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.overview.runs.desc')}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {query.isPending ? (
          <PageSkeleton label={t('analytics.overview.runs.loading')} rows={3} />
        ) : null}
        {query.isError ? (
          <ErrorState
            message={
              isApiError(query.error)
                ? query.error.message
                : t('analytics.overview.runs.loadFailed')
            }
            code={isApiError(query.error) ? query.error.code : undefined}
            onRetry={() => void query.refetch()}
          />
        ) : null}
        {query.data && runs.length === 0 ? (
          <EmptyState
            title={t('analytics.overview.runs.emptyTitle')}
            description={
              canManage
                ? t('analytics.overview.runs.emptyManage')
                : t('analytics.overview.runs.emptyReadOnly')
            }
          />
        ) : null}
        {query.data && runs.length > 0 ? (
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('analytics.overview.runs.col.time')}</TableHead>
                  <TableHead>{t('analytics.overview.runs.col.trigger')}</TableHead>
                  <TableHead>{t('analytics.overview.runs.col.status')}</TableHead>
                  <TableHead>{t('analytics.overview.runs.col.window')}</TableHead>
                  <TableHead>{t('analytics.overview.runs.col.result')}</TableHead>
                  <TableHead>{t('analytics.overview.runs.col.id')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {runs.map((run) => (
                  <TableRow key={run.refreshRunId}>
                    <TableCell className="whitespace-nowrap">
                      {formatDateTime(run.createdAt, { timeZone })}
                    </TableCell>
                    <TableCell>{statusLabel(run.triggerType, locale)}</TableCell>
                    <TableCell>
                      <Badge variant={runBadgeVariant(run.status)}>
                        {statusLabel(run.status, locale)}
                      </Badge>
                    </TableCell>
                    <TableCell className="whitespace-nowrap">
                      {run.windowFrom ?? '—'} ~ {run.windowTo ?? '—'}
                    </TableCell>
                    <TableCell className="text-xs">
                      {t('analytics.overview.runs.result', {
                        succeeded: run.daysSucceeded,
                        total: run.daysTotal,
                        failed: run.daysFailed,
                        rows: run.rowsWritten,
                      })}
                      {run.errorSummary ? (
                        <p
                          className="mt-1 max-w-md break-all text-destructive"
                          title={run.errorSummary}
                        >
                          {run.errorSummary}
                        </p>
                      ) : null}
                    </TableCell>
                    <TableCell
                      className="font-mono text-xs text-muted-foreground"
                      title={run.refreshRunId}
                    >
                      {run.refreshRunId}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableWrapper>
        ) : null}
        {query.data && total > 0 ? (
          <Pagination
            page={page}
            size={size}
            total={total}
            totalPages={totalPages}
            onPageChange={setPage}
            onSizeChange={(next) => {
              setSize(next);
              setPage(0);
            }}
          />
        ) : null}
      </CardContent>
    </Card>
  );
}

/** 显示设置卡（GET/PUT /settings：displayTimezone + weekStart 1..7）。 */
function ReportingSettingsCard({
  ws,
  settings,
  canManage,
}: {
  ws: string;
  settings: ReportingSettings;
  canManage: boolean;
}) {
  const { t, browserTz } = useI18n();
  const timeZone = useAnalyticsTimeZone();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [timezone, setTimezone] = useState(settings.displayTimezone);
  const [weekStart, setWeekStart] = useState(String(settings.weekStart));
  const [saveError, setSaveError] = useState<string | null>(null);

  const mutation = useMutation({
    mutationFn: () =>
      updateReportingSettings(ws, {
        displayTimezone: timezone.trim(),
        weekStart: Number(weekStart),
      }),
    onSuccess: async () => {
      setSaveError(null);
      toast.success(t('analytics.overview.settings.saved'));
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.settings(ws) });
    },
    onError: (error) => {
      setSaveError(
        isApiError(error) && error.status === 400
          ? t('analytics.overview.settings.invalid')
          : isApiError(error)
            ? error.message
            : t('analytics.overview.settings.saveFailed'),
      );
    },
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.overview.settings.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.overview.settings.desc')}</CardDescription>
      </CardHeader>
      <CardContent>
        <form
          className="space-y-3"
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            setSaveError(null);
            mutation.mutate();
          }}
        >
          <div className="grid gap-3 sm:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="analytics-timezone">
                {t('analytics.overview.settings.timezone')}
              </Label>
              <Select
                id="analytics-timezone"
                value={timezone}
                disabled={!canManage}
                onChange={(event) => setTimezone(event.target.value)}
              >
                <option value={browserTz}>
                  {t('analytics.overview.settings.timezoneAuto')} · {browserTz}
                </option>
                {timeZoneOptions()
                  .filter((zone) => zone !== browserTz)
                  .map((zone) => (
                    <option key={zone} value={zone}>
                      {zone}
                    </option>
                  ))}
              </Select>
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="analytics-week-start">
                {t('analytics.overview.settings.weekStart')}
              </Label>
              <Select
                id="analytics-week-start"
                value={weekStart}
                disabled={!canManage}
                onChange={(event) => setWeekStart(event.target.value)}
              >
                {WEEK_DAY_KEYS.map((labelKey, index) => (
                  <option key={labelKey} value={String(index + 1)}>
                    {t(labelKey)}
                  </option>
                ))}
              </Select>
            </div>
          </div>
          {saveError ? (
            <p role="alert" className="text-sm text-destructive">
              {saveError}
            </p>
          ) : null}
          {canManage ? (
            <div className="flex items-center gap-2">
              <Button type="submit" loading={mutation.isPending}>
                {t('analytics.overview.settings.save')}
              </Button>
              <span className="text-xs text-muted-foreground">
                {t('analytics.overview.settings.lastUpdated', {
                  time: formatDateTime(settings.updatedAt, { timeZone }),
                })}
              </span>
            </div>
          ) : (
            <p className="text-sm text-muted-foreground">
              {t('analytics.overview.settings.readOnly')}
            </p>
          )}
        </form>
      </CardContent>
    </Card>
  );
}

/**
 * 核心指标卡（GET /overview，4.10.4）：时间窗/币种筛选入 URL（URL 为状态权威；刷新/分享保留）；
 * 无 currency 时用 byCurrency[]（不跨币种合并）；NULL 显示「—」。
 */
function KpiSection({ ws }: { ws: string }) {
  const { t } = useI18n();
  const { params, setQuery } = useUrlQuery();
  const dateFrom = params.get('dateFrom') ?? '';
  const dateTo = params.get('dateTo') ?? '';
  const currency = (params.get('currency') ?? '').toUpperCase();
  const [form, setForm] = useState({ dateFrom, dateTo, currency });
  const [applyError, setApplyError] = useState<string | null>(null);
  // 前进/后退/清除或外部改写 URL 时，把表单控件同步回 URL 值
  useEffect(() => {
    setForm({ dateFrom, dateTo, currency });
  }, [dateFrom, dateTo, currency]);

  const query = useQuery({
    queryKey: queryKeys.analytics.overview(ws, { dateFrom, dateTo, currency }),
    queryFn: () =>
      getAnalyticsOverview(ws, {
        dateFrom: dateFrom || undefined,
        dateTo: dateTo || undefined,
        currency: currency || undefined,
      }),
  });

  const apply = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (form.dateFrom && form.dateTo && form.dateFrom > form.dateTo) {
      setApplyError(t('analytics.common.dateOrderError'));
      return;
    }
    setApplyError(null);
    setQuery({
      dateFrom: form.dateFrom || null,
      dateTo: form.dateTo || null,
      currency: form.currency.trim().toUpperCase() || null,
    });
  };

  const clear = () => {
    setApplyError(null);
    setQuery({ dateFrom: null, dateTo: null, currency: null });
  };

  const data = query.data;
  const showSingle = Boolean(
    data && data.totals && data.kpis && data.meta.currency && data.meta.dataState !== 'UNKNOWN',
  );

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.overview.kpi.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.overview.kpi.desc')}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={apply}>
          <div className="space-y-1.5">
            <Label htmlFor="kpi-date-from">{t('analytics.common.dateFrom')}</Label>
            <Input
              id="kpi-date-from"
              type="date"
              value={form.dateFrom}
              onChange={(event) => setForm({ ...form, dateFrom: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="kpi-date-to">{t('analytics.common.dateTo')}</Label>
            <Input
              id="kpi-date-to"
              type="date"
              value={form.dateTo}
              onChange={(event) => setForm({ ...form, dateTo: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="kpi-currency">{t('analytics.common.currencyOptional')}</Label>
            <Input
              id="kpi-currency"
              className="w-32"
              maxLength={3}
              placeholder={t('analytics.common.currencyPlaceholder')}
              value={form.currency}
              onChange={(event) => setForm({ ...form, currency: event.target.value })}
            />
          </div>
          <Button type="submit">{t('analytics.common.apply')}</Button>
          <Button type="button" variant="outline" onClick={clear}>
            {t('analytics.common.clear')}
          </Button>
        </form>
        {applyError ? (
          <p role="alert" className="text-sm text-destructive">
            {applyError}
          </p>
        ) : null}
        {query.isPending ? (
          <PageSkeleton label={t('analytics.overview.kpi.loading')} rows={3} />
        ) : null}
        {query.isError ? (
          <ErrorState
            message={
              isApiError(query.error)
                ? query.error.status === 400
                  ? t('analytics.common.invalidQuery')
                  : query.error.message
                : t('analytics.overview.kpi.loadFailed')
            }
            code={isApiError(query.error) ? query.error.code : undefined}
            onRetry={() => void query.refetch()}
          />
        ) : null}
        {data ? (
          <div className="space-y-3">
            <ReportMetaBar meta={data.meta} />
            <ReportDisclosure meta={data.meta} />
            {showSingle && data.totals && data.kpis && data.meta.currency ? (
              <MetricGrid totals={data.totals} kpis={data.kpis} currency={data.meta.currency} />
            ) : data.byCurrency.length > 0 ? (
              <div className="space-y-4">
                <p className="text-xs text-muted-foreground">
                  {t('analytics.overview.kpi.byCurrencyNote')}
                </p>
                {data.byCurrency.map((bucket) => (
                  <div key={bucket.currency} className="space-y-2">
                    <h3 className="text-sm font-medium">
                      {t('analytics.overview.kpi.currencyBucket', { currency: bucket.currency })}
                    </h3>
                    <MetricGrid
                      totals={bucket.totals}
                      kpis={bucket.kpis}
                      currency={bucket.currency}
                    />
                  </div>
                ))}
              </div>
            ) : (
              <EmptyState
                title={t('analytics.overview.kpi.emptyTitle')}
                description={t('analytics.overview.kpi.emptyDesc')}
              />
            )}
          </div>
        ) : null}
      </CardContent>
    </Card>
  );
}

/**
 * 数据概览（4.10；`/analytics/overview`）：
 * 核心指标（GET /overview，4.10.4：dataState/flags/disclosure、byCurrency、NULL 不显示 0）+
 * 数据新鲜度（data-freshness）+ 手动刷新（POST refresh，同步 200，不轮询）+ 刷新记录（refresh-runs）+ 显示设置（settings）。
 * 收入/利润页仍为门禁禁用态（R3-05）；as-of 仍为门禁禁用态（R3-02）。
 */
export function AnalyticsOverviewPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const canManage = useCan('analytics:manage');
  const settingsQuery = useQuery({
    queryKey: queryKeys.analytics.settings(ws),
    queryFn: () => getReportingSettings(ws),
  });

  return (
    <div className="space-y-4">
      <KpiSection ws={ws} />
      <FreshnessCard ws={ws} />
      <ManualRefreshCard ws={ws} />
      <RefreshRunsCard ws={ws} />
      {settingsQuery.isPending ? (
        <PageSkeleton label={t('analytics.overview.settings.loading')} rows={2} />
      ) : null}
      {settingsQuery.isError ? (
        <ErrorState
          message={
            isApiError(settingsQuery.error)
              ? settingsQuery.error.message
              : t('analytics.overview.settings.loadFailed')
          }
          code={isApiError(settingsQuery.error) ? settingsQuery.error.code : undefined}
          onRetry={() => void settingsQuery.refetch()}
        />
      ) : null}
      {settingsQuery.data ? (
        <ReportingSettingsCard
          key={`${ws}:${settingsQuery.data.updatedAt ?? 'default'}`}
          ws={ws}
          settings={settingsQuery.data}
          canManage={canManage}
        />
      ) : null}
    </div>
  );
}
