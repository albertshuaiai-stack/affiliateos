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
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useUrlQuery } from '@/lib/url-state';
import { Pagination } from '@/components/Pagination';

const SOURCES = [
  { key: 'cost', label: '费用数据' },
  { key: 'conversion', label: '转化数据' },
  { key: 'revenue', label: '收入数据' },
] as const;

const WEEK_DAYS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'];

function lagText(seconds: number | null): string {
  if (seconds === null || seconds === undefined) return '—';
  if (seconds < 60) return `${seconds} 秒`;
  if (seconds < 3600) return `${Math.round(seconds / 60)} 分钟`;
  if (seconds < 86400) return `${(seconds / 3600).toFixed(1)} 小时`;
  return `${(seconds / 86400).toFixed(1)} 天`;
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

function refreshErrorText(error: unknown): string {
  if (isApiError(error)) {
    if (error.status === 409 || error.code === 'ANALYTICS_REFRESH_IN_PROGRESS') {
      return '已有刷新正在执行，请稍后再试。';
    }
    if (error.status === 400) {
      return '刷新窗口参数无效（开始日期不能晚于结束日期，窗口最多 366 天）。';
    }
    return error.message;
  }
  return '刷新失败，请稍后重试。';
}

/** 数据新鲜度卡（GET /data-freshness）：三源新鲜度 + 整体状态 + 最近刷新。 */
function FreshnessCard({ ws }: { ws: string }) {
  const query = useQuery({
    queryKey: queryKeys.analytics.freshness(ws),
    queryFn: () => getAnalyticsFreshness(ws),
  });
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">数据新鲜度</h2>
        </CardTitle>
        <CardDescription>
          各数据源最近成功刷新时间、最大指标日与延迟；整体是否需要刷新。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {query.isPending ? <PageSkeleton label="正在加载数据新鲜度…" rows={2} /> : null}
        {query.isError ? (
          <ErrorState
            message={isApiError(query.error) ? query.error.message : '加载数据新鲜度失败'}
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
  return (
    <>
      <div className="flex flex-wrap items-center gap-2 text-sm">
        <span className="text-muted-foreground">整体状态</span>
        <Badge variant={data.overallStale ? 'warning' : 'success'}>
          {data.overallStale ? '需要刷新' : '数据新鲜'}
        </Badge>
      </div>
      <TableWrapper>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>数据源</TableHead>
              <TableHead>最近成功</TableHead>
              <TableHead>最大指标日</TableHead>
              <TableHead>延迟</TableHead>
              <TableHead>状态</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {SOURCES.map((source) => {
              const state = data[source.key];
              return (
                <TableRow key={source.key}>
                  <TableCell>{source.label}</TableCell>
                  <TableCell>{formatDateTime(state.lastSuccessAt)}</TableCell>
                  <TableCell>{state.maxMetricDate ?? '—'}</TableCell>
                  <TableCell>{lagText(state.lagSeconds)}</TableCell>
                  <TableCell>
                    {state.lastSuccessAt === null ? (
                      <Badge variant="secondary">尚未刷新</Badge>
                    ) : state.stale ? (
                      <Badge variant="warning">已过期</Badge>
                    ) : (
                      <Badge variant="success">新鲜</Badge>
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
          ? '刷新已完成。'
          : `刷新结束：${statusLabel(result.status)}。`,
      );
      // 刷新后一并重取新鲜度、刷新记录、指标卡（概览）等 analytics 命名空间数据（手动刷新，不轮询）
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.all(ws) });
    },
    onError: (error) => {
      setRefreshError(refreshErrorText(error));
    },
  });

  if (!canManage) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">手动刷新</h2>
          </CardTitle>
          <CardDescription>重新计算指标数据（同步执行，完成后刷新新鲜度与记录）。</CardDescription>
        </CardHeader>
        <CardContent>
          <p className="text-sm text-muted-foreground">只读：手动刷新需要管理权限。</p>
        </CardContent>
      </Card>
    );
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">手动刷新</h2>
        </CardTitle>
        <CardDescription>
          重新计算指标数据；同步执行，点击后等待完成（不自动轮询）。窗口留空时按服务端默认范围。
        </CardDescription>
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
            <Label htmlFor="analytics-window-from">窗口开始（可选）</Label>
            <Input
              id="analytics-window-from"
              type="date"
              value={windowFrom}
              onChange={(event) => setWindowFrom(event.target.value)}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="analytics-window-to">窗口结束（可选）</Label>
            <Input
              id="analytics-window-to"
              type="date"
              value={windowTo}
              onChange={(event) => setWindowTo(event.target.value)}
            />
          </div>
          <Button type="submit" loading={mutation.isPending}>
            立即刷新
          </Button>
        </form>
        {refreshError ? (
          <p role="alert" className="mt-3 text-sm text-destructive">
            {refreshError}
          </p>
        ) : null}
        <p className="mt-3 text-xs text-muted-foreground">
          刷新完成后可查看下方刷新记录；同一工作区同时只允许一个刷新在执行。
        </p>
      </CardContent>
    </Card>
  );
}

/** 刷新记录卡（GET /refresh-runs，Spring 分页）。 */
function RefreshRunsCard({ ws }: { ws: string }) {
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
          <h2 className="text-base font-semibold">刷新记录</h2>
        </CardTitle>
        <CardDescription>最近的手动/定时刷新运行；显示窗口、结果与写入行数。</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {query.isPending ? <PageSkeleton label="正在加载刷新记录…" rows={3} /> : null}
        {query.isError ? (
          <ErrorState
            message={isApiError(query.error) ? query.error.message : '加载刷新记录失败'}
            code={isApiError(query.error) ? query.error.code : undefined}
            onRetry={() => void query.refetch()}
          />
        ) : null}
        {query.data && runs.length === 0 ? (
          <EmptyState
            title="暂无刷新记录"
            description={
              canManage
                ? '点击「立即刷新」后在此查看刷新记录。'
                : '管理员手动刷新后会在此显示记录。'
            }
          />
        ) : null}
        {query.data && runs.length > 0 ? (
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>时间</TableHead>
                  <TableHead>触发</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>窗口</TableHead>
                  <TableHead>结果</TableHead>
                  <TableHead>记录 ID</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {runs.map((run) => (
                  <TableRow key={run.refreshRunId}>
                    <TableCell className="whitespace-nowrap">
                      {formatDateTime(run.createdAt)}
                    </TableCell>
                    <TableCell>{statusLabel(run.triggerType)}</TableCell>
                    <TableCell>
                      <Badge variant={runBadgeVariant(run.status)}>{statusLabel(run.status)}</Badge>
                    </TableCell>
                    <TableCell className="whitespace-nowrap">
                      {run.windowFrom ?? '—'} ~ {run.windowTo ?? '—'}
                    </TableCell>
                    <TableCell className="text-xs">
                      成功 {run.daysSucceeded} / 共 {run.daysTotal} 天（失败 {run.daysFailed}）·
                      写入 {run.rowsWritten} 行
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
      toast.success('显示设置已保存。');
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.settings(ws) });
    },
    onError: (error) => {
      setSaveError(
        isApiError(error) && error.status === 400
          ? '显示设置无效：时区需为有效时区（如 Asia/Shanghai），周起始日需为 1–7。'
          : isApiError(error)
            ? error.message
            : '保存显示设置失败，请稍后重试。',
      );
    },
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">显示设置</h2>
        </CardTitle>
        <CardDescription>报表展示的时区与周起始日（影响周维度与日期展示）。</CardDescription>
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
              <Label htmlFor="analytics-timezone">显示时区</Label>
              <Input
                id="analytics-timezone"
                value={timezone}
                maxLength={64}
                placeholder="Asia/Shanghai"
                disabled={!canManage}
                onChange={(event) => setTimezone(event.target.value)}
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="analytics-week-start">周起始日</Label>
              <Select
                id="analytics-week-start"
                value={weekStart}
                disabled={!canManage}
                onChange={(event) => setWeekStart(event.target.value)}
              >
                {WEEK_DAYS.map((label, index) => (
                  <option key={label} value={String(index + 1)}>
                    {label}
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
                保存显示设置
              </Button>
              <span className="text-xs text-muted-foreground">
                最近更新：{formatDateTime(settings.updatedAt)}
              </span>
            </div>
          ) : (
            <p className="text-sm text-muted-foreground">只读：修改显示设置需要管理权限。</p>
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
      setApplyError('开始日期不能晚于结束日期。');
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
          <h2 className="text-base font-semibold">核心指标</h2>
        </CardTitle>
        <CardDescription>
          按所选时间范围与币种汇总（默认最近 30 天）；不跨币种合计；缺失值显示「—」，不显示 0。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={apply}>
          <div className="space-y-1.5">
            <Label htmlFor="kpi-date-from">开始日期</Label>
            <Input
              id="kpi-date-from"
              type="date"
              value={form.dateFrom}
              onChange={(event) => setForm({ ...form, dateFrom: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="kpi-date-to">结束日期</Label>
            <Input
              id="kpi-date-to"
              type="date"
              value={form.dateTo}
              onChange={(event) => setForm({ ...form, dateTo: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="kpi-currency">币种（可选）</Label>
            <Input
              id="kpi-currency"
              className="w-32"
              maxLength={3}
              placeholder="如 USD"
              value={form.currency}
              onChange={(event) => setForm({ ...form, currency: event.target.value })}
            />
          </div>
          <Button type="submit">应用筛选</Button>
          <Button type="button" variant="outline" onClick={clear}>
            清除筛选
          </Button>
        </form>
        {applyError ? (
          <p role="alert" className="text-sm text-destructive">
            {applyError}
          </p>
        ) : null}
        {query.isPending ? <PageSkeleton label="正在加载指标…" rows={3} /> : null}
        {query.isError ? (
          <ErrorState
            message={
              isApiError(query.error)
                ? query.error.status === 400
                  ? '查询参数无效（日期范围不合法或超过 366 天）。'
                  : query.error.message
                : '加载核心指标失败'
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
                  不跨币种合并：按币种分别展示（如需合并口径，请选择币种后重新查询）。
                </p>
                {data.byCurrency.map((bucket) => (
                  <div key={bucket.currency} className="space-y-2">
                    <h3 className="text-sm font-medium">币种 {bucket.currency}</h3>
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
                title="所选时间范围内暂无指标数据"
                description="可以调整时间范围或清除币种筛选后重试；数据新鲜度与刷新记录见下方。"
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
      {settingsQuery.isPending ? <PageSkeleton label="正在加载显示设置…" rows={2} /> : null}
      {settingsQuery.isError ? (
        <ErrorState
          message={
            isApiError(settingsQuery.error) ? settingsQuery.error.message : '加载显示设置失败'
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
