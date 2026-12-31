import { useRef, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useParams } from 'react-router';
import {
  createAnalyticsExport,
  downloadAnalyticsExport,
  getAnalyticsExport,
  listAnalyticsExports,
  type AnalyticsExportJob,
  type AnalyticsExportReportType,
} from '@/api/analytics';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { useToast } from '@/components/feedback/Toast';
import { Pagination } from '@/components/Pagination';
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
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const REPORT_TYPES: { value: AnalyticsExportReportType; label: string }[] = [
  { value: 'OVERVIEW_TREND', label: '概览趋势（每日指标）' },
  { value: 'CAMPAIGN_PERFORMANCE', label: 'Campaign 表现（按 Campaign 每日）' },
];

const EXPORT_STATUS_LABELS: Record<string, string> = {
  QUEUED: '排队中',
  RUNNING: '生成中',
  SUCCEEDED: '已完成',
  FAILED: '失败',
  EXPIRED: '已过期',
};

const STATUS_FILTERS = ['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'EXPIRED'] as const;

function exportStatusLabel(status: string | null): string {
  if (!status) return '—';
  return EXPORT_STATUS_LABELS[status] ?? status;
}

function exportStatusVariant(status: string | null): BadgeVariant {
  switch (status) {
    case 'SUCCEEDED':
      return 'success';
    case 'FAILED':
      return 'danger';
    case 'EXPIRED':
      return 'secondary';
    case 'QUEUED':
    case 'RUNNING':
      return 'info';
    default:
      return 'outline';
  }
}

function reportTypeLabel(type: string | null): string {
  if (!type) return '—';
  return REPORT_TYPES.find((item) => item.value === type)?.label ?? type;
}

function formatFileSize(bytes: number | null): string {
  if (bytes === null || bytes === undefined) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function paramsText(params: Record<string, unknown> | null): string {
  if (!params) return '—';
  const from = typeof params.dateFrom === 'string' ? params.dateFrom : '—';
  const to = typeof params.dateTo === 'string' ? params.dateTo : '—';
  const currency = typeof params.currency === 'string' ? ` · ${params.currency}` : '';
  return `${from} ~ ${to}${currency}`;
}

function failureText(job: AnalyticsExportJob): string | null {
  if (job.status === 'EXPIRED') return '文件已过期，请重新创建导出。';
  if (job.status !== 'FAILED') return null;
  if (job.errorCode === 'ROW_LIMIT_EXCEEDED') {
    return '导出行数超过上限（200000 行），请缩小时间范围。';
  }
  return job.errorMessage ?? '导出失败，请重试。';
}

function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `exp-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function saveBlob(blob: Blob, filename: string): void {
  if (typeof URL.createObjectURL !== 'function') return;
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  anchor.rel = 'noopener';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function createErrorText(error: unknown): string {
  if (isApiError(error)) {
    if (error.status === 429 || error.code === 'ANALYTICS_EXPORT_QUOTA_EXCEEDED') {
      return '今日导出配额已用完（或并发导出任务过多），请稍后再试。';
    }
    if (error.status === 400) {
      return '导出参数无效（日期必填、开始不晚于结束、范围最多 366 天、币种为 3 位字母）。';
    }
    if (error.status === 403) return '没有导出权限。';
    return error.message;
  }
  return '创建导出失败，请稍后重试。';
}

function downloadErrorText(error: unknown): string {
  if (isApiError(error)) {
    if (error.code === 'ANALYTICS_EXPORT_NOT_READY' || error.status === 409) {
      if (error.code === 'ANALYTICS_EXPORT_EXPIRED') {
        return '导出文件已过期（保留 7 天），请重新创建导出。';
      }
      if (error.code === 'ANALYTICS_EXPORT_FAILED') return '导出失败，无法下载。';
      if (error.code === 'ANALYTICS_EXPORT_NOT_READY') return '导出尚未完成，请稍后刷新再试。';
    }
    if (error.code === 'ANALYTICS_EXPORT_NOT_FOUND' || error.status === 404) {
      return '导出任务不存在或已无权访问。';
    }
    if (error.status === 403) return '没有导出权限。';
    return error.message;
  }
  return '下载失败，请稍后重试。';
}

/**
 * 导出页（4.10.6 `/analytics/exports`；路由守卫 analytics:export；OWNER/ADMIN）：
 * 创建导出 job（reportType=OVERVIEW_TREND/CAMPAIGN_PERFORMANCE；dateFrom+dateTo 必填 ≤366 天；currency 可选；
 * Idempotency-Key 重试安全；202 → 排队中）+ 任务列表（状态筛选/分页入 URL；手动「刷新列表」/「刷新状态」，不自动轮询）+
 * 下载 CSV（fetch + JWT → Blob；token 不进 URL；7 天过期/409 中文）+ 429 配额中文；R3-05 披露由后端 CSV 文件头/列提供。
 */
export function AnalyticsExportsPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const queryClient = useQueryClient();
  const toast = useToast();
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const statusFilter = params.get('status') ?? '';

  const [reportType, setReportType] = useState<AnalyticsExportReportType>('OVERVIEW_TREND');
  const [dateFrom, setDateFrom] = useState('');
  const [dateTo, setDateTo] = useState('');
  const [currency, setCurrency] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const idemRef = useRef<string | null>(null);

  const resetIdem = () => {
    idemRef.current = null;
  };

  const listQuery = useQuery({
    queryKey: queryKeys.analytics.exports(ws, { status: statusFilter, page, size }),
    queryFn: () =>
      listAnalyticsExports(ws, {
        status: statusFilter || undefined,
        page,
        size,
      }),
  });

  const createMutation = useMutation({
    mutationFn: (key: string) =>
      createAnalyticsExport(
        ws,
        {
          reportType,
          params: {
            dateFrom,
            dateTo,
            ...(currency.trim() ? { currency: currency.trim().toUpperCase() } : {}),
          },
        },
        key,
      ),
    onSuccess: async (result) => {
      idemRef.current = null;
      setFormError(null);
      toast.success(`导出任务已创建（${exportStatusLabel(result.status)}），稍后在此查看进度。`);
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.exportsAll(ws) });
    },
    onError: (error) => {
      setFormError(createErrorText(error));
    },
  });

  const refreshJobMutation = useMutation({
    mutationFn: (exportId: string) => getAnalyticsExport(ws, exportId),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.exportsAll(ws) });
    },
    onError: () => {
      toast.error('刷新任务状态失败，请稍后重试。');
    },
  });

  const downloadMutation = useMutation({
    mutationFn: (job: AnalyticsExportJob) => downloadAnalyticsExport(ws, job.exportId),
    onSuccess: async ({ blob, filename }) => {
      saveBlob(blob, filename);
      toast.success(`已开始下载：${filename}。`);
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.exportsAll(ws) });
    },
    onError: (error) => {
      const message = downloadErrorText(error);
      setActionError(message);
      toast.error(message);
    },
  });

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!dateFrom || !dateTo) {
      setFormError('请选择开始日期和结束日期。');
      return;
    }
    if (dateFrom > dateTo) {
      setFormError('开始日期不能晚于结束日期。');
      return;
    }
    const rangeDays =
      Math.round(
        (Date.parse(`${dateTo}T00:00:00Z`) - Date.parse(`${dateFrom}T00:00:00Z`)) / 86_400_000,
      ) + 1;
    if (rangeDays > 366) {
      setFormError('导出时间范围最多 366 天。');
      return;
    }
    if (currency.trim() && !/^[A-Za-z]{3}$/.test(currency.trim())) {
      setFormError('币种需为 3 位字母（如 USD）。');
      return;
    }
    setFormError(null);
    setActionError(null);
    // 同一次提交（含网络失败后重试）复用同一 Idempotency-Key；成功后/改表单则换新
    if (!idemRef.current) idemRef.current = createIdempotencyKey();
    createMutation.mutate(idemRef.current);
  };

  const data = listQuery.data;
  const jobs = data?.items ?? [];
  const total = data?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">创建导出</h2>
          </CardTitle>
          <CardDescription>
            异步生成 CSV（文件保留 7 天）；含后端披露行与数据状态列。消费方请跳过以 # 开头的行。
          </CardDescription>
        </CardHeader>
        <CardContent>
          <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={submit}>
            <div className="space-y-1.5">
              <Label htmlFor="ex-report-type">报表类型</Label>
              <Select
                id="ex-report-type"
                className="w-64"
                value={reportType}
                onChange={(event) => {
                  resetIdem();
                  setReportType(event.target.value as AnalyticsExportReportType);
                }}
              >
                {REPORT_TYPES.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </Select>
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="ex-date-from">开始日期</Label>
              <Input
                id="ex-date-from"
                type="date"
                value={dateFrom}
                onChange={(event) => {
                  resetIdem();
                  setDateFrom(event.target.value);
                }}
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="ex-date-to">结束日期</Label>
              <Input
                id="ex-date-to"
                type="date"
                value={dateTo}
                onChange={(event) => {
                  resetIdem();
                  setDateTo(event.target.value);
                }}
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="ex-currency">币种（可选）</Label>
              <Input
                id="ex-currency"
                className="w-32"
                maxLength={3}
                placeholder="如 USD"
                value={currency}
                onChange={(event) => {
                  resetIdem();
                  setCurrency(event.target.value);
                }}
              />
            </div>
            <Button type="submit" loading={createMutation.isPending}>
              创建导出
            </Button>
          </form>
          {formError ? (
            <p role="alert" className="mt-3 text-sm text-destructive">
              {formError}
            </p>
          ) : null}
          <p className="mt-3 text-xs text-muted-foreground">
            报表类型仅支持「概览趋势」与「Campaign 表现」；日期必填、范围最多 366 天。
          </p>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">导出任务</h2>
          </CardTitle>
          <CardDescription>
            不自动轮询：可点「刷新列表」或对单个任务「刷新状态」；完成后可下载 CSV（保留 7
            天，过期需重新创建）。
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-3">
          <div className="flex flex-wrap items-end gap-3">
            <div className="space-y-1.5">
              <Label htmlFor="ex-status">状态</Label>
              <Select
                id="ex-status"
                className="w-36"
                value={statusFilter}
                onChange={(event) => setQuery({ status: event.target.value || null, page: null })}
              >
                <option value="">全部</option>
                {STATUS_FILTERS.map((status) => (
                  <option key={status} value={status}>
                    {exportStatusLabel(status)}
                  </option>
                ))}
              </Select>
            </div>
            <Button
              type="button"
              variant="outline"
              loading={listQuery.isFetching}
              onClick={() => void listQuery.refetch()}
            >
              刷新列表
            </Button>
          </div>
          {actionError ? (
            <p role="alert" className="text-sm text-destructive">
              {actionError}
            </p>
          ) : null}
          {listQuery.isPending ? <PageSkeleton label="正在加载导出任务…" rows={3} /> : null}
          {listQuery.isError ? (
            <ErrorState
              message={isApiError(listQuery.error) ? listQuery.error.message : '加载导出任务失败'}
              code={isApiError(listQuery.error) ? listQuery.error.code : undefined}
              onRetry={() => void listQuery.refetch()}
            />
          ) : null}
          {data && jobs.length === 0 ? (
            <EmptyState
              title="暂无导出任务"
              description="在上方创建导出后，这里会显示任务进度、行数与下载入口。"
            />
          ) : null}
          {data && jobs.length > 0 ? (
            <TableWrapper>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>创建时间</TableHead>
                    <TableHead>报表类型</TableHead>
                    <TableHead>参数</TableHead>
                    <TableHead>状态</TableHead>
                    <TableHead>结果</TableHead>
                    <TableHead>过期时间</TableHead>
                    <TableHead>操作</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {jobs.map((job) => {
                    const downloadable = job.status === 'SUCCEEDED';
                    const pending = job.status === 'QUEUED' || job.status === 'RUNNING';
                    const failure = failureText(job);
                    return (
                      <TableRow key={job.exportId}>
                        <TableCell className="whitespace-nowrap">
                          {formatDateTime(job.createdAt)}
                        </TableCell>
                        <TableCell>{reportTypeLabel(job.reportType)}</TableCell>
                        <TableCell className="whitespace-nowrap">
                          {paramsText(job.params)}
                        </TableCell>
                        <TableCell>
                          <Badge
                            variant={exportStatusVariant(job.status)}
                            title={job.status ?? undefined}
                          >
                            {exportStatusLabel(job.status)}
                          </Badge>
                        </TableCell>
                        <TableCell className="text-xs">
                          {job.rowCount !== null ? `${job.rowCount} 行 · ` : ''}
                          {formatFileSize(job.fileSizeBytes)}
                          {job.downloadedCount > 0 ? ` · 已下载 ${job.downloadedCount} 次` : ''}
                          {failure ? (
                            <p className="mt-1 max-w-xs break-words text-destructive">{failure}</p>
                          ) : null}
                        </TableCell>
                        <TableCell className="whitespace-nowrap">
                          {job.expiresAt ? formatDateTime(job.expiresAt) : '—'}
                        </TableCell>
                        <TableCell>
                          <div className="flex flex-wrap gap-2">
                            {downloadable ? (
                              <Button
                                size="sm"
                                loading={
                                  downloadMutation.isPending &&
                                  downloadMutation.variables?.exportId === job.exportId
                                }
                                onClick={() => {
                                  setActionError(null);
                                  downloadMutation.mutate(job);
                                }}
                              >
                                下载 CSV
                              </Button>
                            ) : null}
                            {pending ? (
                              <Button
                                size="sm"
                                variant="outline"
                                loading={
                                  refreshJobMutation.isPending &&
                                  refreshJobMutation.variables === job.exportId
                                }
                                onClick={() => {
                                  setActionError(null);
                                  refreshJobMutation.mutate(job.exportId);
                                }}
                              >
                                刷新状态
                              </Button>
                            ) : null}
                            {!downloadable && !pending ? (
                              <span className="text-xs text-muted-foreground">
                                {job.status === 'EXPIRED' ? '过期，需重新创建' : '不可下载'}
                              </span>
                            ) : null}
                          </div>
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            </TableWrapper>
          ) : null}
          {data && total > 0 ? (
            <Pagination
              page={page}
              size={size}
              total={total}
              totalPages={totalPages}
              onPageChange={(nextPage) =>
                setQuery({ page: nextPage === 0 ? null : String(nextPage) })
              }
              onSizeChange={(nextSize) =>
                setQuery({ size: nextSize === 20 ? null : String(nextSize), page: null })
              }
            />
          ) : null}
        </CardContent>
      </Card>
    </div>
  );
}
