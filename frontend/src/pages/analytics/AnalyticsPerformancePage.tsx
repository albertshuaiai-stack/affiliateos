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
import { queryKeys } from '@/lib/queryKeys';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const GROUP_OPTIONS = [
  { value: 'campaign', label: '按 Campaign' },
  { value: 'offer', label: '按 Offer' },
  { value: 'channel', label: '按渠道' },
  { value: 'content', label: '按内容' },
] as const;

/** 后端 sortBy 白名单（AnalyticsReportService.SORT_FIELDS；默认 cost；desc 默认 true；NULL 排最后）。 */
const SORT_OPTIONS = [
  { value: 'cost', label: '花费' },
  { value: 'clicks', label: '点击' },
  { value: 'impressions', label: '展示' },
  { value: 'conversions_approved', label: '已批准转化' },
  { value: 'conversions_pending', label: '待处理转化' },
  { value: 'commission_approved', label: '已批准佣金' },
  { value: 'commission_pending', label: '待处理佣金' },
  { value: 'roas', label: 'ROAS' },
  { value: 'epc', label: 'EPC' },
  { value: 'cpa', label: 'CPA' },
  { value: 'cvr', label: 'CVR' },
  { value: 'ctr', label: 'CTR' },
  { value: 'contributionMargin', label: '贡献毛利（估算）' },
] as const;

/**
 * 表现报表（4.10.4 `/analytics/performance`，groupBy=campaign|offer|channel|content）：
 * 筛选（groupBy/dateFrom/dateTo/currency）、排序（sortBy/order）、分页（page/size）全部入 URL（URL 为状态权威；刷新/分享保留）；
 * dataState/flags/disclosure（R3-05）+ 表（每行单币种；不跨币种合计）+ 服务端分页；NULL 显示「—」；
 * Campaign 行可点进 Campaign 详情；不自动轮询；收入/利润页仍门禁禁用（R3-05）、as-of 仍门禁禁用（R3-02）。
 */
export function AnalyticsPerformancePage() {
  const { ws = '' } = useParams<{ ws: string }>();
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
      setApplyError('开始日期不能晚于结束日期。');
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
          <h2 className="text-base font-semibold">表现报表</h2>
        </CardTitle>
        <CardDescription>
          按所选维度汇总（默认按 Campaign；时间范围默认最近 30
          天）；不跨币种合计；缺失值显示「—」，不显示
          0。筛选/排序/分页均保留在链接中（刷新、分享不丢）。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={apply}>
          <div className="space-y-1.5">
            <Label htmlFor="pf-group-by">维度</Label>
            <Select
              id="pf-group-by"
              className="w-40"
              value={form.groupBy}
              onChange={(event) => setForm({ ...form, groupBy: event.target.value })}
            >
              {GROUP_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </Select>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-date-from">开始日期</Label>
            <Input
              id="pf-date-from"
              type="date"
              value={form.dateFrom}
              onChange={(event) => setForm({ ...form, dateFrom: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-date-to">结束日期</Label>
            <Input
              id="pf-date-to"
              type="date"
              value={form.dateTo}
              onChange={(event) => setForm({ ...form, dateTo: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-currency">币种（可选）</Label>
            <Input
              id="pf-currency"
              className="w-32"
              maxLength={3}
              placeholder="如 USD"
              value={form.currency}
              onChange={(event) => setForm({ ...form, currency: event.target.value })}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-sort-by">排序字段</Label>
            <Select
              id="pf-sort-by"
              className="w-44"
              value={form.sortBy}
              onChange={(event) => setForm({ ...form, sortBy: event.target.value })}
            >
              {SORT_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </Select>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-order">排序顺序</Label>
            <Select
              id="pf-order"
              className="w-28"
              value={form.order}
              onChange={(event) =>
                setForm({ ...form, order: event.target.value === 'asc' ? 'asc' : 'desc' })
              }
            >
              <option value="desc">降序</option>
              <option value="asc">升序</option>
            </Select>
          </div>
          <Button type="submit">应用筛选</Button>
        </form>
        {applyError ? (
          <p role="alert" className="text-sm text-destructive">
            {applyError}
          </p>
        ) : null}

        {query.isPending ? <PageSkeleton label="正在加载表现数据…" rows={4} /> : null}
        {query.isError ? (
          <ErrorState
            message={
              isApiError(query.error)
                ? query.error.status === 400
                  ? '查询参数无效（日期范围不合法或超过 366 天）。'
                  : query.error.message
                : '加载表现报表失败'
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
                title="所选条件下暂无表现数据"
                description="可以调整时间范围、维度或清除币种筛选后重试。"
              />
            ) : (
              <TableWrapper>
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead>维度</TableHead>
                      <TableHead>币种</TableHead>
                      <TableHead>花费</TableHead>
                      <TableHead>点击</TableHead>
                      <TableHead>展示</TableHead>
                      <TableHead>已批准转化</TableHead>
                      <TableHead>已批准佣金</TableHead>
                      <TableHead>CTR</TableHead>
                      <TableHead>CVR</TableHead>
                      <TableHead>ROAS</TableHead>
                      <TableHead>ROI</TableHead>
                      <TableHead>贡献毛利（估算）</TableHead>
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
