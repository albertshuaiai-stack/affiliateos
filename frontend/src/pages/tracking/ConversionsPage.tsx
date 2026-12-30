import { useEffect, useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { listOffers } from '@/api/affiliate';
import { listCampaigns } from '@/api/campaigns';
import { listConversions } from '@/api/tracking';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { Pagination } from '@/components/Pagination';
import { StatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Select } from '@/components/ui/select';
import {
  Table,
  TableBody,
  TableCell,
  TableEmpty,
  TableHead,
  TableHeader,
  TableRow,
  TableWrapper,
} from '@/components/ui/table';
import {
  CONVERSION_STATUSES,
  MATCH_STATUSES,
  attributionLevelLabel,
  defaultDateRange,
  formatInstant,
  moneyText,
} from '@/features/tracking/options';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusBadgeText } from '@/lib/statusLabels';
import { useUrlQuery } from '@/lib/url-state';

interface FilterDraft {
  dateFrom: string;
  dateTo: string;
  status: string;
  matchStatus: string;
  offerId: string;
  campaignId: string;
  isTest: string;
}

/**
 * 转化列表（4.6，`/tracking/conversions`）：
 * 归因日（campaignLocalDate）/ 状态 / 匹配状态 / Offer / Campaign / 测试数据 筛选入 URL；分页（后端 page 0 起）；
 * 默认日期范围最近 7 天（归因日按账户时区由后端计算；前端只展示，不做时区换算）。
 */
export function ConversionsPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const defaults = defaultDateRange();
  const dateFrom = params.get('dateFrom') ?? defaults.dateFrom;
  const dateTo = params.get('dateTo') ?? defaults.dateTo;
  const status = params.get('status') ?? '';
  const matchStatus = params.get('matchStatus') ?? '';
  const offerId = params.get('offerId') ?? '';
  const campaignId = params.get('campaignId') ?? '';
  const isTest = params.get('isTest') ?? 'false';
  const page = Math.max(0, Number(params.get('page') ?? '0') || 0);
  const sizeRaw = Number(params.get('size') ?? '20') || 20;
  const size = Math.min(100, Math.max(1, sizeRaw));

  const readDraft = (): FilterDraft => ({
    dateFrom,
    dateTo,
    status,
    matchStatus,
    offerId,
    campaignId,
    isTest,
  });
  const [draft, setDraft] = useState<FilterDraft>(readDraft);
  useEffect(() => {
    setDraft({
      dateFrom: params.get('dateFrom') ?? defaults.dateFrom,
      dateTo: params.get('dateTo') ?? defaults.dateTo,
      status: params.get('status') ?? '',
      matchStatus: params.get('matchStatus') ?? '',
      offerId: params.get('offerId') ?? '',
      campaignId: params.get('campaignId') ?? '',
      isTest: params.get('isTest') ?? 'false',
    });
    // 仅跟随 URL 参数变化；defaults 每天变化可忽略
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [params]);

  const listQuery = useQuery({
    queryKey: queryKeys.tracking.conversions(ws, {
      dateFrom,
      dateTo,
      status,
      matchStatus,
      offerId,
      campaignId,
      isTest,
      page,
      size,
    }),
    queryFn: () =>
      listConversions(ws, {
        dateFrom,
        dateTo,
        status: status || undefined,
        matchStatus: matchStatus || undefined,
        offerId: offerId || undefined,
        campaignId: campaignId || undefined,
        isTest: isTest === 'true' ? true : isTest === 'false' ? false : undefined,
        page,
        size,
      }),
    enabled: ws.length > 0,
    placeholderData: keepPreviousData,
  });

  const offersQuery = useQuery({
    queryKey: queryKeys.affiliate.offers(ws, { page: 0, size: 100, trackingPicker: true }),
    queryFn: () => listOffers(ws, { page: 0, size: 100 }),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });
  const campaignsQuery = useQuery({
    queryKey: queryKeys.campaigns.list(ws, { page: 0, size: 100, trackingPicker: true }),
    queryFn: () => listCampaigns(ws, { page: 0, size: 100 }),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });
  const offers = offersQuery.data?.items ?? [];
  const campaigns = campaignsQuery.data?.items ?? [];

  const applyFilters = (event: FormEvent) => {
    event.preventDefault();
    setQuery({
      dateFrom: draft.dateFrom || null,
      dateTo: draft.dateTo || null,
      status: draft.status || null,
      matchStatus: draft.matchStatus || null,
      offerId: draft.offerId || null,
      campaignId: draft.campaignId || null,
      isTest: draft.isTest === 'false' ? null : draft.isTest || null,
      page: null,
    });
  };

  const clearFilters = () => {
    setQuery({
      dateFrom: null,
      dateTo: null,
      status: null,
      matchStatus: null,
      offerId: null,
      campaignId: null,
      isTest: null,
      page: null,
      size: null,
    });
  };

  const hasFilter =
    params.get('dateFrom') !== null ||
    params.get('dateTo') !== null ||
    status !== '' ||
    matchStatus !== '' ||
    offerId !== '' ||
    campaignId !== '' ||
    isTest !== 'false';

  const list = listQuery.data;
  const total = list?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted-foreground">
          按归因日（账户时区）查看转化；默认最近 7 天，测试数据默认排除。
        </p>
      </div>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={applyFilters} className="flex flex-wrap items-end gap-3">
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">归因日（起）</span>
              <Input
                aria-label="归因日起"
                type="date"
                className="h-8 w-36"
                value={draft.dateFrom}
                onChange={(event) => setDraft({ ...draft, dateFrom: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">归因日（止）</span>
              <Input
                aria-label="归因日止"
                type="date"
                className="h-8 w-36"
                value={draft.dateTo}
                onChange={(event) => setDraft({ ...draft, dateTo: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">状态</span>
              <Select
                aria-label="按状态筛选"
                className="h-8 w-32"
                value={draft.status}
                onChange={(event) => setDraft({ ...draft, status: event.target.value })}
              >
                <option value="">全部</option>
                {CONVERSION_STATUSES.map((option) => (
                  <option key={option} value={option}>
                    {statusBadgeText(option)}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">匹配状态</span>
              <Select
                aria-label="按匹配状态筛选"
                className="h-8 w-32"
                value={draft.matchStatus}
                onChange={(event) => setDraft({ ...draft, matchStatus: event.target.value })}
              >
                <option value="">全部</option>
                {MATCH_STATUSES.map((option) => (
                  <option key={option} value={option}>
                    {statusBadgeText(option)}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">Offer</span>
              <Select
                aria-label="按 Offer 筛选"
                className="h-8 w-48"
                value={draft.offerId}
                onChange={(event) => setDraft({ ...draft, offerId: event.target.value })}
              >
                <option value="">全部</option>
                {offers.map((offer) => (
                  <option key={offer.id} value={offer.id}>
                    {offer.name}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">Campaign</span>
              <Select
                aria-label="按 Campaign 筛选"
                className="h-8 w-48"
                value={draft.campaignId}
                onChange={(event) => setDraft({ ...draft, campaignId: event.target.value })}
              >
                <option value="">全部</option>
                {campaigns.map((campaign) => (
                  <option key={campaign.id} value={campaign.id}>
                    {campaign.name}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">测试数据</span>
              <Select
                aria-label="测试数据范围"
                className="h-8 w-36"
                value={draft.isTest}
                onChange={(event) => setDraft({ ...draft, isTest: event.target.value })}
              >
                <option value="false">排除（默认）</option>
                <option value="true">仅测试数据</option>
                <option value="">全部</option>
              </Select>
            </label>
            <Button type="submit" size="sm">
              应用筛选
            </Button>
            {hasFilter ? (
              <Button type="button" size="sm" variant="outline" onClick={clearFilters}>
                清除筛选
              </Button>
            ) : null}
          </form>
        </CardContent>
      </Card>

      {listQuery.isPending ? (
        <LoadingState label="正在加载转化…" />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载转化列表失败'}
          code={isApiError(listQuery.error) ? listQuery.error.code : undefined}
          onRetry={() => {
            void listQuery.refetch();
          }}
        />
      ) : (
        <>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>归因日</TableHead>
                  <TableHead>转化时间</TableHead>
                  <TableHead>订单 / 转化 ID</TableHead>
                  <TableHead>平台 / 账号</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>匹配 / 归因</TableHead>
                  <TableHead>Campaign / Offer</TableHead>
                  <TableHead>佣金</TableHead>
                  <TableHead>金额</TableHead>
                  <TableHead>版本</TableHead>
                  <TableHead>更新时间</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {list && list.items.length > 0 ? (
                  list.items.map((item) => (
                    <TableRow key={item.id}>
                      <TableCell className="whitespace-nowrap">
                        {item.campaignLocalDate ?? '—'}
                      </TableCell>
                      <TableCell
                        className="whitespace-nowrap"
                        title={item.conversionTime ?? undefined}
                      >
                        {formatInstant(item.conversionTime)}
                      </TableCell>
                      <TableCell>
                        <div className="font-medium">{item.externalConversionId}</div>
                        {item.externalOrderId ? (
                          <div className="text-xs text-muted-foreground">
                            {item.externalOrderId}
                          </div>
                        ) : null}
                        {item.isTest ? (
                          <span className="mt-0.5 inline-block rounded bg-warning-soft px-1.5 py-0.5 text-xs text-warning-foreground">
                            测试
                          </span>
                        ) : null}
                      </TableCell>
                      <TableCell>
                        <div>{item.trafficSource ?? '—'}</div>
                        <div className="text-xs text-muted-foreground">
                          {item.externalAccountId ?? '—'}
                        </div>
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={item.status} />
                      </TableCell>
                      <TableCell>
                        <div className="flex flex-col gap-0.5">
                          <StatusBadge status={item.matchStatus} />
                          <span className="text-xs text-muted-foreground">
                            {attributionLevelLabel(item.attributionLevel)}
                          </span>
                        </div>
                      </TableCell>
                      <TableCell>
                        <div className="flex flex-col gap-0.5">
                          {item.campaignId ? (
                            <Link
                              to={`/w/${ws}/campaigns/${item.campaignId}`}
                              className="text-primary underline-offset-4 hover:underline"
                            >
                              {item.campaignId}
                            </Link>
                          ) : (
                            <span className="text-muted-foreground">—</span>
                          )}
                          {item.offerId ? (
                            <Link
                              to={`/w/${ws}/affiliate/offers/${item.offerId}`}
                              className="text-xs text-primary underline-offset-4 hover:underline"
                            >
                              {item.offerId}
                            </Link>
                          ) : null}
                        </div>
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {moneyText(item.commissionAmount, item.commissionCurrency)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {moneyText(item.amount, item.amountCurrency)}
                      </TableCell>
                      <TableCell>v{item.attributionVersion}</TableCell>
                      <TableCell className="whitespace-nowrap">
                        {formatDateTime(item.updatedAt)}
                      </TableCell>
                      <TableCell>
                        <Link
                          to={`/w/${ws}/tracking/conversions/${item.id}`}
                          className="text-primary underline-offset-4 hover:underline"
                        >
                          查看详情
                        </Link>
                      </TableCell>
                    </TableRow>
                  ))
                ) : (
                  <TableEmpty colSpan={12}>
                    {hasFilter ? (
                      <EmptyState
                        title="没有匹配的转化"
                        description="可以调整筛选条件（归因日 / 状态 / 匹配状态）后重试，或清除筛选查看全部。"
                        action={
                          <Button size="sm" variant="outline" onClick={clearFilters}>
                            清除筛选
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title="还没有转化"
                        description="回传（postback）到达并入库后，转化会出现在这里；可稍后点刷新查看。"
                      />
                    )}
                  </TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <Pagination
              page={page}
              size={size}
              total={total}
              totalPages={totalPages}
              onPageChange={(nextPage) => setQuery({ page: String(nextPage) })}
              onSizeChange={(nextSize) => setQuery({ size: String(nextSize), page: null })}
            />
            <Button
              size="sm"
              variant="outline"
              onClick={() => {
                void listQuery.refetch();
              }}
            >
              刷新
            </Button>
          </div>
        </>
      )}
    </div>
  );
}
