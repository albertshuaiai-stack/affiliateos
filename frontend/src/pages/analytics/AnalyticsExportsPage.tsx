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
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';
import { useAnalyticsTimeZone } from '@/features/analytics/timezone';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

type TFn = (key: MessageKey, params?: Record<string, string | number>) => string;

const REPORT_TYPE_KEYS: Record<string, MessageKey> = {
  OVERVIEW_TREND: 'analytics.exports.type.overviewTrend',
  CAMPAIGN_PERFORMANCE: 'analytics.exports.type.campaignPerformance',
};

const REPORT_TYPES: { value: AnalyticsExportReportType; labelKey: MessageKey }[] = [
  { value: 'OVERVIEW_TREND', labelKey: 'analytics.exports.type.overviewTrend' },
  { value: 'CAMPAIGN_PERFORMANCE', labelKey: 'analytics.exports.type.campaignPerformance' },
];

const EXPORT_STATUS_KEYS: Record<string, MessageKey> = {
  QUEUED: 'analytics.exports.status.queued',
  RUNNING: 'analytics.exports.status.running',
  SUCCEEDED: 'analytics.exports.status.succeeded',
  FAILED: 'analytics.exports.status.failed',
  EXPIRED: 'analytics.exports.status.expired',
};

const STATUS_FILTERS = ['QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'EXPIRED'] as const;

function exportStatusLabel(status: string | null, t: TFn): string {
  if (!status) return '—';
  const key = EXPORT_STATUS_KEYS[status];
  return key ? t(key) : status;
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

function reportTypeLabel(type: string | null, t: TFn): string {
  if (!type) return '—';
  const key = REPORT_TYPE_KEYS[type];
  return key ? t(key) : type;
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

function failureText(job: AnalyticsExportJob, t: TFn): string | null {
  if (job.status === 'EXPIRED') return t('analytics.exports.failure.expired');
  if (job.status !== 'FAILED') return null;
  if (job.errorCode === 'ROW_LIMIT_EXCEEDED') return t('analytics.exports.failure.rowLimit');
  return job.errorMessage ?? t('analytics.exports.failure.generic');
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

function createErrorText(error: unknown, t: TFn): string {
  if (isApiError(error)) {
    if (error.status === 429 || error.code === 'ANALYTICS_EXPORT_QUOTA_EXCEEDED') {
      return t('analytics.exports.err.quota');
    }
    if (error.status === 400) return t('analytics.exports.err.badRequest');
    if (error.status === 403) return t('analytics.exports.err.forbidden');
    return error.message;
  }
  return t('analytics.exports.err.createFailed');
}

function downloadErrorText(error: unknown, t: TFn): string {
  if (isApiError(error)) {
    if (error.status === 409) {
      if (error.code === 'ANALYTICS_EXPORT_EXPIRED')
        return t('analytics.exports.downloadErr.expired');
      if (error.code === 'ANALYTICS_EXPORT_FAILED')
        return t('analytics.exports.downloadErr.failed');
      if (error.code === 'ANALYTICS_EXPORT_NOT_READY') {
        return t('analytics.exports.downloadErr.notReady');
      }
    }
    if (error.code === 'ANALYTICS_EXPORT_NOT_FOUND' || error.status === 404) {
      return t('analytics.exports.downloadErr.notFound');
    }
    if (error.status === 403) return t('analytics.exports.downloadErr.forbidden');
    return error.message;
  }
  return t('analytics.exports.downloadErr.generic');
}

/**
 * 导出页（`/analytics/exports`；路由守卫 analytics:export；OWNER/ADMIN）：
 * 创建导出 job（OVERVIEW_TREND / CAMPAIGN_PERFORMANCE；dateFrom+dateTo 必填 ≤366 天；currency 可选；
 * Idempotency-Key 重试安全；202 → 排队中）+ 任务列表（状态筛选/分页入 URL；手动「刷新列表」/「刷新状态」，不自动轮询）+
 * 下载 CSV（fetch + JWT → Blob；token 不进 URL；7 天过期/409 中文）+ 429 配额中文；R3-05 披露由后端 CSV 文件头/列提供。
 * i18n v1.4：全部文案走 t()（中文默认/英文可切）。
 */
export function AnalyticsExportsPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const queryClient = useQueryClient();
  const toast = useToast();
  const { t } = useI18n();
  const timeZone = useAnalyticsTimeZone();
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
      toast.success(
        t('analytics.exports.created', { status: exportStatusLabel(result.status, t) }),
      );
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.exportsAll(ws) });
    },
    onError: (error) => {
      setFormError(createErrorText(error, t));
    },
  });

  const refreshJobMutation = useMutation({
    mutationFn: (exportId: string) => getAnalyticsExport(ws, exportId),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.exportsAll(ws) });
    },
    onError: () => {
      toast.error(t('analytics.exports.refreshJobFailed'));
    },
  });

  const downloadMutation = useMutation({
    mutationFn: (job: AnalyticsExportJob) => downloadAnalyticsExport(ws, job.exportId),
    onSuccess: async ({ blob, filename }) => {
      saveBlob(blob, filename);
      toast.success(t('analytics.exports.downloadStarted', { filename }));
      await queryClient.invalidateQueries({ queryKey: queryKeys.analytics.exportsAll(ws) });
    },
    onError: (error) => {
      const message = downloadErrorText(error, t);
      setActionError(message);
      toast.error(message);
    },
  });

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!dateFrom || !dateTo) {
      setFormError(t('analytics.exports.err.missingDates'));
      return;
    }
    if (dateFrom > dateTo) {
      setFormError(t('analytics.common.dateOrderError'));
      return;
    }
    const rangeDays =
      Math.round(
        (Date.parse(`${dateTo}T00:00:00Z`) - Date.parse(`${dateFrom}T00:00:00Z`)) / 86_400_000,
      ) + 1;
    if (rangeDays > 366) {
      setFormError(t('analytics.exports.err.range'));
      return;
    }
    if (currency.trim() && !/^[A-Za-z]{3}$/.test(currency.trim())) {
      setFormError(t('analytics.exports.err.currency'));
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
            <h2 className="text-base font-semibold">{t('analytics.exports.create.title')}</h2>
          </CardTitle>
          <CardDescription>{t('analytics.exports.create.desc')}</CardDescription>
        </CardHeader>
        <CardContent>
          <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={submit}>
            <div className="space-y-1.5">
              <Label htmlFor="ex-report-type">{t('analytics.exports.reportType')}</Label>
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
                    {t(option.labelKey)}
                  </option>
                ))}
              </Select>
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="ex-date-from">{t('analytics.common.dateFrom')}</Label>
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
              <Label htmlFor="ex-date-to">{t('analytics.common.dateTo')}</Label>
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
              <Label htmlFor="ex-currency">{t('analytics.common.currencyOptional')}</Label>
              <Input
                id="ex-currency"
                className="w-32"
                maxLength={3}
                placeholder={t('analytics.common.currencyPlaceholder')}
                value={currency}
                onChange={(event) => {
                  resetIdem();
                  setCurrency(event.target.value);
                }}
              />
            </div>
            <Button type="submit" loading={createMutation.isPending}>
              {t('analytics.exports.submit')}
            </Button>
          </form>
          {formError ? (
            <p role="alert" className="mt-3 text-sm text-destructive">
              {formError}
            </p>
          ) : null}
          <p className="mt-3 text-xs text-muted-foreground">{t('analytics.exports.note')}</p>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('analytics.exports.jobs.title')}</h2>
          </CardTitle>
          <CardDescription>{t('analytics.exports.jobs.desc')}</CardDescription>
        </CardHeader>
        <CardContent className="space-y-3">
          <div className="flex flex-wrap items-end gap-3">
            <div className="space-y-1.5">
              <Label htmlFor="ex-status">{t('analytics.exports.filter.status')}</Label>
              <Select
                id="ex-status"
                className="w-36"
                value={statusFilter}
                onChange={(event) => setQuery({ status: event.target.value || null, page: null })}
              >
                <option value="">{t('analytics.exports.filter.all')}</option>
                {STATUS_FILTERS.map((status) => (
                  <option key={status} value={status}>
                    {exportStatusLabel(status, t)}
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
              {t('analytics.exports.refreshList')}
            </Button>
          </div>
          {actionError ? (
            <p role="alert" className="text-sm text-destructive">
              {actionError}
            </p>
          ) : null}
          {listQuery.isPending ? (
            <PageSkeleton label={t('analytics.exports.loading')} rows={3} />
          ) : null}
          {listQuery.isError ? (
            <ErrorState
              message={
                isApiError(listQuery.error)
                  ? listQuery.error.message
                  : t('analytics.exports.loadFailed')
              }
              code={isApiError(listQuery.error) ? listQuery.error.code : undefined}
              onRetry={() => void listQuery.refetch()}
            />
          ) : null}
          {data && jobs.length === 0 ? (
            <EmptyState
              title={t('analytics.exports.empty.title')}
              description={t('analytics.exports.empty.desc')}
            />
          ) : null}
          {data && jobs.length > 0 ? (
            <TableWrapper>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>{t('analytics.exports.col.createdAt')}</TableHead>
                    <TableHead>{t('analytics.exports.col.reportType')}</TableHead>
                    <TableHead>{t('analytics.exports.col.params')}</TableHead>
                    <TableHead>{t('analytics.exports.col.status')}</TableHead>
                    <TableHead>{t('analytics.exports.col.result')}</TableHead>
                    <TableHead>{t('analytics.exports.col.expiresAt')}</TableHead>
                    <TableHead>{t('analytics.exports.col.actions')}</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {jobs.map((job) => {
                    const downloadable = job.status === 'SUCCEEDED';
                    const pending = job.status === 'QUEUED' || job.status === 'RUNNING';
                    const failure = failureText(job, t);
                    return (
                      <TableRow key={job.exportId}>
                        <TableCell className="whitespace-nowrap">
                          {formatDateTime(job.createdAt, { timeZone })}
                        </TableCell>
                        <TableCell>{reportTypeLabel(job.reportType, t)}</TableCell>
                        <TableCell className="whitespace-nowrap">
                          {paramsText(job.params)}
                        </TableCell>
                        <TableCell>
                          <Badge
                            variant={exportStatusVariant(job.status)}
                            title={job.status ?? undefined}
                          >
                            {exportStatusLabel(job.status, t)}
                          </Badge>
                        </TableCell>
                        <TableCell className="text-xs">
                          {job.rowCount !== null
                            ? `${t('analytics.exports.rows', { rows: job.rowCount })} · `
                            : ''}
                          {formatFileSize(job.fileSizeBytes)}
                          {job.downloadedCount > 0
                            ? ` · ${t('analytics.exports.downloaded', { count: job.downloadedCount })}`
                            : ''}
                          {failure ? (
                            <p className="mt-1 max-w-xs break-words text-destructive">{failure}</p>
                          ) : null}
                        </TableCell>
                        <TableCell className="whitespace-nowrap">
                          {job.expiresAt ? formatDateTime(job.expiresAt, { timeZone }) : '—'}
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
                                {t('analytics.exports.download')}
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
                                {t('analytics.exports.refreshJob')}
                              </Button>
                            ) : null}
                            {!downloadable && !pending ? (
                              <span className="text-xs text-muted-foreground">
                                {job.status === 'EXPIRED'
                                  ? t('analytics.exports.action.expiredOnly')
                                  : t('analytics.exports.action.notDownloadable')}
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
