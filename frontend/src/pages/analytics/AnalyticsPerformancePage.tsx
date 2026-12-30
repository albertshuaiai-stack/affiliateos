import { useState, type FormEvent } from 'react';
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
  ReportDisclosure,
  ReportMetaBar,
  formatCount,
  formatMoney,
  formatRatio,
  formatRatioPercent,
} from '@/features/analytics/report';
import { queryKeys } from '@/lib/queryKeys';

const GROUP_OPTIONS = [
  { value: 'campaign', label: '按 Campaign' },
  { value: 'offer', label: '按 Offer' },
  { value: 'channel', label: '按渠道' },
  { value: 'content', label: '按内容' },
] as const;

/**
 * 表现报表（4.10.4 `/analytics/performance`，groupBy=campaign|offer|channel|content）：
 * dataState/flags/disclosure（R3-05）+ 表（每行单币种；不跨币种合计）+ 服务端分页；NULL 显示「—」；
 * Campaign 行可点进 Campaign 详情；不自动轮询；收入/利润页仍门禁禁用（R3-05）、as-of 仍门禁禁用（R3-02）。
 */
export function AnalyticsPerformancePage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const [groupBy, setGroupBy] = useState('campaign');
  const [dateFrom, setDateFrom] = useState('');
  const [dateTo, setDateTo] = useState('');
  const [currency, setCurrency] = useState('');
  const [applied, setApplied] = useState({
    groupBy: 'campaign',
    dateFrom: '',
    dateTo: '',
    currency: '',
  });
  const [applyError, setApplyError] = useState<string | null>(null);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const query = useQuery({
    queryKey: queryKeys.analytics.performance(ws, { ...applied, page, size }),
    queryFn: () =>
      getAnalyticsPerformance(ws, {
        groupBy: applied.groupBy,
        dateFrom: applied.dateFrom || undefined,
        dateTo: applied.dateTo || undefined,
        currency: applied.currency || undefined,
        page,
        size,
      }),
  });

  const apply = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (dateFrom && dateTo && dateFrom > dateTo) {
      setApplyError('开始日期不能晚于结束日期。');
      return;
    }
    setApplyError(null);
    setApplied({ groupBy, dateFrom, dateTo, currency: currency.trim().toUpperCase() });
    setPage(0);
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
          天）；不跨币种合计；缺失值显示「—」，不显示 0。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <form className="flex flex-wrap items-end gap-3" noValidate onSubmit={apply}>
          <div className="space-y-1.5">
            <Label htmlFor="pf-group-by">维度</Label>
            <Select
              id="pf-group-by"
              className="w-40"
              value={groupBy}
              onChange={(event) => setGroupBy(event.target.value)}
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
              value={dateFrom}
              onChange={(event) => setDateFrom(event.target.value)}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-date-to">结束日期</Label>
            <Input
              id="pf-date-to"
              type="date"
              value={dateTo}
              onChange={(event) => setDateTo(event.target.value)}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="pf-currency">币种（可选）</Label>
            <Input
              id="pf-currency"
              className="w-32"
              maxLength={3}
              placeholder="如 USD"
              value={currency}
              onChange={(event) => setCurrency(event.target.value)}
            />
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
                      const linkable = applied.groupBy === 'campaign' && Boolean(row.key.id);
                      return (
                        <TableRow
                          key={`${row.key.type ?? applied.groupBy}:${row.key.id ?? row.key.label ?? ''}:${row.currency}`}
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
                onPageChange={setPage}
                onSizeChange={(next) => {
                  setSize(next);
                  setPage(0);
                }}
              />
            ) : null}
          </div>
        ) : null}
      </CardContent>
    </Card>
  );
}
