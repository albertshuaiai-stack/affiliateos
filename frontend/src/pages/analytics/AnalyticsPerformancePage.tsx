import { useEffect, useState, type FormEvent } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router';
import { getAnalyticsPerformance } from '@/api/analytics';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { Pagination } from '@/components/Pagination';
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
import {
  formatCount,
  formatMoney,
  formatRatio,
  formatRatioPercent,
} from '@/features/analytics/format';
import { ReportDisclosure, ReportMetaBar } from '@/features/analytics/report';
import { useI18n } from '@/i18n/I18nProvider';
import { queryKeys } from '@/lib/queryKeys';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const GROUP_OPTIONS = [
  { value: 'campaign', labelKey: 'analytics.performance.group.campaign' },
  { value: 'offer', labelKey: 'analytics.performance.group.offer' },
  { value: 'channel', labelKey: 'analytics.performance.group.channel' },
  { value: 'content', labelKey: 'analytics.performance.group.content' },
] as const;

/** 后端 sortBy 白名单（AnalyticsReportService.SORT_FIELDS；默认 cost；desc 默认 true；NULL 排最后）。 */
const SORT_OPTIONS = [
  { value: 'cost', labelKey: 'analytics.sort.cost' },
  { value: 'clicks', labelKey: 'analytics.sort.clicks' },
  { value: 'impressions', labelKey: 'analytics.sort.impressions' },
  { value: 'conversions_approved', labelKey: 'analytics.sort.convApproved' },
  { value: 'conversions_pending', labelKey: 'analytics.sort.convPending' },
  { value: 'commission_approved', labelKey: 'analytics.sort.commApproved' },
  { value: 'commission_pending', labelKey: 'analytics.sort.commPending' },
  { value: 'roas', labelKey: 'analytics.sort.roas' },
  { value: 'epc', labelKey: 'analytics.sort.epc' },
  { value: 'cpa', labelKey: 'analytics.sort.cpa' },
  { value: 'cvr', labelKey: 'analytics.sort.cvr' },
  { value: 'ctr', labelKey: 'analytics.sort.ctr' },
  { value: 'contributionMargin', labelKey: 'analytics.sort.contribution' },
] as const;

/**
 * 表现报表（4.10.4 `/analytics/performance`，groupBy=campaign|offer|channel|content）：
 * 筛选（groupBy/dateFrom/dateTo/currency）、排序（sortBy/order）、分页（page/size）全部入 URL（URL 为状态权威；刷新/分享保留）；
 * dataState/flags/disclosure（R3-05）+ 表（每行单币种；不跨币种合计）+ 服务端分页；NULL 显示「—」；
 * Campaign 行可点进 Campaign 详情；不自动轮询；收入/利润页仍门禁禁用（R3-05）、as-of 仍门禁禁用（R3-02）。
 */
export function AnalyticsPerformancePage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const { t } = useI18n();
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const groupBy = params.get('groupBy') ?? 'campaign';
  const dateFrom = params.get('dateFrom') ?? '';
  const dateTo = params.get('dateTo') ?? '';
  const currency = (params.get('currency') ?? '').toUpperCase();
  const sortBy = params.get('sortBy') ?? 'cost';
  const order = params.get('order') === 'asc' ? 'asc' : 'desc';

  const [form, setForm] = useState({ groupBy, dateFrom, dateTo, currency, sortBy, order });
  const [applyError, setApplyError] = useState<string | null>(null);
  // URL 是状态权威：前进/后退/清除或外部改写 URL 时，把表单控件同步回 URL 值
  useEffect(() => {
    setForm({ groupBy, dateFrom, dateTo, currency, sortBy, order });
  }, [groupBy, dateFrom, dateTo, currency, sortBy, order]);

  const query = useQuery({
    queryKey: queryKeys.analytics.performance(ws, {
      groupBy,
      dateFrom,
      dateTo,
      currency,
      sortBy,
      order,
      page,
      size,
    }),
    queryFn: () =>
      getAnalyticsPerformance(ws, {
        groupBy,
        dateFrom: dateFrom || undefined,
        dateTo: dateTo || undefined,
        currency: currency || undefined,
        sortBy,
        desc: order === 'desc',
        page,
        size,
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
      groupBy: form.groupBy === 'campaign' ? null : form.groupBy,
      dateFrom: form.dateFrom || null,
      dateTo: form.dateTo || null,
      currency: form.currency.trim().toUpperCase() || null,
      sortBy: form.sortBy === 'cost' ? null : form.sortBy,
      order: form.order === 'desc' ? null : 'asc',
      page: null,
    });
  };

  const data = query.data;
  const rows = data?.rows ?? [];
  const total = data?.totalElements ?? 0;
  const totalPages = Math.max(1, data?.totalPages ?? Math.ceil(total / size));

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.performance.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.performance.desc')}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={apply}>
          <div className="space-y-1.5">
            <Label htmlFor="pf-group-by">{t('analytics.performance.dimension')}</Label>
            <Select
              id="pf-group-by"
              className="w-40"
              value={form.groupBy}
              onChange={(event) => setForm({ ...form, groupBy: event.target.value })}
            >
              {GROUP_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {t(option.labelKey)}
                </option>
              ))}
            </Select>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-date-from">{t('analytics.common.dateFrom')}</Label>
            <Input
              id="pf-date-from"
              type="date"
              value={form.dateFrom}
              onChange={(event) => setForm({ ...form, dateFrom: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-date-to">{t('analytics.common.dateTo')}</Label>
            <Input
              id="pf-date-to"
              type="date"
              value={form.dateTo}
              onChange={(event) => setForm({ ...form, dateTo: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-currency">{t('analytics.common.currencyOptional')}</Label>
            <Input
              id="pf-currency"
              className="w-32"
              maxLength={3}
              placeholder={t('analytics.common.currencyPlaceholder')}
              value={form.currency}
              onChange={(event) => setForm({ ...form, currency: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-sort-by">{t('analytics.performance.sortBy')}</Label>
            <Select
              id="pf-sort-by"
              className="w-44"
              value={form.sortBy}
              onChange={(event) => setForm({ ...form, sortBy: event.target.value })}
            >
              {SORT_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {t(option.labelKey)}
                </option>
              ))}
            </Select>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-order">{t('analytics.performance.sortOrder')}</Label>
            <Select
              id="pf-order"
              className="w-28"
              value={form.order}
              onChange={(event) =>
                setForm({ ...form, order: event.target.value === 'asc' ? 'asc' : 'desc' })
              }
            >
              <option value="desc">{t('analytics.performance.descending')}</option>
              <option value="asc">{t('analytics.performance.ascending')}</option>
            </Select>
          </div>
          <Button type="submit">{t('analytics.common.apply')}</Button>
        </form>
        {applyError ? (
          <p role="alert" className="text-sm text-destructive">
            {applyError}
          </p>
        ) : null}

        {query.isPending ? (
          <PageSkeleton label={t('analytics.performance.loading')} rows={4} />
        ) : null}
        {query.isError ? (
          <ErrorState
            message={
              isApiError(query.error)
                ? query.error.status === 400
                  ? t('analytics.common.invalidQuery')
                  : query.error.message
                : t('analytics.performance.loadFailed')
            }
            code={isApiError(query.error) ? query.error.code : undefined}
            onRetry={() => void query.refetch()}
          />
        ) : null}
        {data ? (
          <div className="space-y-3">
            <ReportMetaBar meta={data.meta} />
            <ReportDisclosure meta={data.meta} />
            {rows.length === 0 ? (
              <EmptyState
                title={t('analytics.performance.emptyTitle')}
                description={t('analytics.performance.emptyDesc')}
              />
            ) : (
              <TableWrapper>
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead>{t('analytics.performance.col.dimension')}</TableHead>
                      <TableHead>{t('analytics.performance.col.currency')}</TableHead>
                      <TableHead>{t('analytics.performance.col.cost')}</TableHead>
                      <TableHead>{t('analytics.performance.col.clicks')}</TableHead>
                      <TableHead>{t('analytics.performance.col.impressions')}</TableHead>
                      <TableHead>{t('analytics.performance.col.convApproved')}</TableHead>
                      <TableHead>{t('analytics.performance.col.commissionApproved')}</TableHead>
                      <TableHead>{t('analytics.performance.col.ctr')}</TableHead>
                      <TableHead>{t('analytics.performance.col.cvr')}</TableHead>
                      <TableHead>{t('analytics.performance.col.roas')}</TableHead>
                      <TableHead>{t('analytics.performance.col.roi')}</TableHead>
                      <TableHead>{t('analytics.performance.col.contribution')}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {rows.map((row) => {
                      const dimension = row.key.label ?? row.key.id ?? '—';
                      const linkable = groupBy === 'campaign' && Boolean(row.key.id);
                      return (
                        <TableRow
                          key={`${row.key.type ?? groupBy}:${row.key.id ?? row.key.label ?? ''}:${row.currency}`}
                        >
                          <TableCell className="max-w-56 truncate" title={row.key.id ?? dimension}>
                            {linkable ? (
                              <Link
                                className="text-primary hover:underline"
                                to={`/w/${ws}/campaigns/${row.key.id}`}
                              >
                                {dimension}
                              </Link>
                            ) : (
                              dimension
                            )}
                          </TableCell>
                          <TableCell>{row.currency}</TableCell>
                          <TableCell className="whitespace-nowrap font-mono">
                            {formatMoney(row.measures.cost, row.currency)}
                          </TableCell>
                          <TableCell className="font-mono">
                            {formatCount(row.measures.clicks)}
                          </TableCell>
                          <TableCell className="font-mono">
                            {formatCount(row.measures.impressions)}
                          </TableCell>
                          <TableCell className="font-mono">
                            {formatCount(row.measures.conversions.approved)}
                          </TableCell>
                          <TableCell className="whitespace-nowrap font-mono">
                            {formatMoney(row.measures.commission.approved, row.currency)}
                          </TableCell>
                          <TableCell className="font-mono">
                            {formatRatioPercent(row.kpis.ctr)}
                          </TableCell>
                          <TableCell className="font-mono">
                            {formatRatioPercent(row.kpis.cvr)}
                          </TableCell>
                          <TableCell className="font-mono">{formatRatio(row.kpis.roas)}</TableCell>
                          <TableCell className="font-mono">{formatRatio(row.kpis.roi)}</TableCell>
                          <TableCell className="whitespace-nowrap font-mono">
                            {formatMoney(row.kpis.contributionMargin, row.currency)}
                          </TableCell>
                        </TableRow>
                      );
                    })}
                  </TableBody>
                </Table>
              </TableWrapper>
            )}
            {rows.length > 0 ? (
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
          </div>
        ) : null}
      </CardContent>
    </Card>
  );
}
