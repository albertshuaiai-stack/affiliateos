import { useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { listOffers } from '@/api/affiliate';
import { listCampaigns } from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { Pagination } from '@/components/Pagination';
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
import { CampaignStatusBadge } from '@/features/campaigns/StatusBadge';
import { formatBudget } from '@/features/campaigns/options';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const CAMPAIGN_LIST_STATUSES = ['DRAFT', 'ACTIVE', 'PAUSED', 'COMPLETED'] as const;

interface FilterDraft {
  offerId: string;
  status: string;
  country: string;
  tag: string;
  customer: string;
}

function readDraft(params: URLSearchParams): FilterDraft {
  return {
    offerId: params.get('offerId') ?? '',
    status: params.get('status') ?? '',
    country: params.get('country') ?? '',
    tag: params.get('tag') ?? '',
    customer: params.get('googleAdsCustomerId') ?? '',
  };
}

/** Campaign 列表（设计 §5.1 F）：筛选/分页入 URL；新建走 /campaigns/new 独立页（campaigns:manage）。 */
export function CampaignsPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const navigate = useNavigate();
  const canManage = useCan('campaigns:manage');
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const offerId = params.get('offerId') ?? '';
  const status = params.get('status') ?? '';
  const country = params.get('country') ?? '';
  const tag = params.get('tag') ?? '';
  const customer = params.get('googleAdsCustomerId') ?? '';
  const includeArchivedParam = params.get('includeArchived') === '1';
  const includeArchived = canManage && (includeArchivedParam || status === 'ARCHIVED');
  const [draft, setDraft] = useState<FilterDraft>(() => readDraft(params));

  useEffect(() => {
    setDraft(readDraft(params));
  }, [params]);

  const listQuery = useQuery({
    queryKey: queryKeys.campaigns.list(ws, {
      page,
      size,
      offerId,
      status,
      country,
      tag,
      googleAdsCustomerId: customer,
      includeArchived,
    }),
    queryFn: () =>
      listCampaigns(ws, {
        page,
        size,
        offerId: offerId || undefined,
        status: status || undefined,
        country: country || undefined,
        tag: tag || undefined,
        googleAdsCustomerId: customer ? customer.replace(/-/g, '') : undefined,
        includeArchived: includeArchived ? true : undefined,
      }),
    enabled: ws.length > 0,
    placeholderData: keepPreviousData,
  });

  const offersQuery = useQuery({
    queryKey: queryKeys.affiliate.offers(ws, { page: 0, size: 100, picker: true }),
    queryFn: () => listOffers(ws, { page: 0, size: 100 }),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });
  const offers = offersQuery.data?.items ?? [];

  const applyFilters = (event: FormEvent) => {
    event.preventDefault();
    const nextStatus = draft.status;
    setQuery({
      offerId: draft.offerId || null,
      status: nextStatus || null,
      country: draft.country.trim().toUpperCase() || null,
      tag: draft.tag.trim().toLowerCase() || null,
      googleAdsCustomerId: draft.customer.trim() || null,
      includeArchived: nextStatus === 'ARCHIVED' || includeArchivedParam ? '1' : null,
      page: null,
    });
  };

  const clearFilters = () => {
    setQuery({
      offerId: null,
      status: null,
      country: null,
      tag: null,
      googleAdsCustomerId: null,
      includeArchived: null,
      page: null,
    });
  };

  const hasFilter =
    offerId !== '' ||
    status !== '' ||
    country !== '' ||
    tag !== '' ||
    customer !== '' ||
    includeArchivedParam;

  const list = listQuery.data;
  const currentPage = list?.page ?? page;
  const currentSize = list?.size ?? size;
  const total = list?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / currentSize));

  const statusOptions = canManage
    ? [...CAMPAIGN_LIST_STATUSES, 'ARCHIVED']
    : [...CAMPAIGN_LIST_STATUSES];

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold">Campaigns</h1>
          <p className="text-sm text-muted-foreground">
            Campaign：创建、状态操作与 Ad Groups / Launch Tasks / Tracking Links / Placements /
            Mappings。
          </p>
        </div>
        {canManage ? (
          <Button onClick={() => navigate(`/w/${ws}/campaigns/new`)}>新建 Campaign</Button>
        ) : (
          <span className="text-xs text-muted-foreground">
            只读：你没有修改权限，不能创建/修改 Campaign。
          </span>
        )}
      </div>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={applyFilters} className="flex flex-wrap items-end gap-3">
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">按 Offer 筛选</span>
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
              <span className="text-xs text-muted-foreground">按状态筛选</span>
              <Select
                aria-label="按状态筛选"
                className="h-8 w-32"
                value={draft.status}
                onChange={(event) => setDraft({ ...draft, status: event.target.value })}
              >
                <option value="">全部</option>
                {statusOptions.map((option) => (
                  <option key={option} value={option}>
                    {statusLabel(option)}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">Country（两位代码）</span>
              <Input
                aria-label="按 Country 筛选"
                className="h-8 w-24"
                maxLength={2}
                value={draft.country}
                onChange={(event) => setDraft({ ...draft, country: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">Tag</span>
              <Input
                aria-label="按 Tag 筛选"
                className="h-8 w-32"
                value={draft.tag}
                onChange={(event) => setDraft({ ...draft, tag: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">Google Ads Customer ID</span>
              <Input
                aria-label="按 Google Ads Customer ID 筛选"
                className="h-8 w-44"
                placeholder="可含横杠，提交去横杠"
                value={draft.customer}
                onChange={(event) => setDraft({ ...draft, customer: event.target.value })}
              />
            </label>
            {canManage ? (
              <label className="flex h-8 items-center gap-2 text-sm">
                <input
                  type="checkbox"
                  className="h-4 w-4"
                  checked={includeArchivedParam || status === 'ARCHIVED'}
                  onChange={(event) => {
                    const checked = event.target.checked;
                    setQuery({
                      includeArchived: checked ? '1' : null,
                      status: checked
                        ? status || null
                        : status === 'ARCHIVED'
                          ? null
                          : status || null,
                      page: null,
                    });
                  }}
                />
                <span>包含已归档</span>
              </label>
            ) : null}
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
        <LoadingState label="正在加载 Campaign…" />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载 Campaign 列表失败'}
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
                  <TableHead>名称 / Code</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>Offer</TableHead>
                  <TableHead>流量源</TableHead>
                  <TableHead>Country</TableHead>
                  <TableHead>Daily Budget</TableHead>
                  <TableHead>更新时间</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {list && list.items.length > 0 ? (
                  list.items.map((campaign) => (
                    <TableRow key={campaign.id}>
                      <TableCell>
                        <div className="font-medium">{campaign.name}</div>
                        <div className="font-mono text-xs text-muted-foreground">
                          {campaign.code}
                        </div>
                      </TableCell>
                      <TableCell>
                        <CampaignStatusBadge status={campaign.status} />
                      </TableCell>
                      <TableCell>
                        <Link
                          to={`/w/${ws}/affiliate/offers/${campaign.offerId}`}
                          className="text-primary underline-offset-4 hover:underline"
                        >
                          {campaign.offerName || campaign.offerId}
                        </Link>
                      </TableCell>
                      <TableCell>{campaign.trafficSourceCode}</TableCell>
                      <TableCell>{campaign.country}</TableCell>
                      <TableCell>
                        {formatBudget(campaign.dailyBudget, campaign.budgetCurrency)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {formatDateTime(campaign.updatedAt)}
                      </TableCell>
                      <TableCell>
                        <Link
                          to={`/w/${ws}/campaigns/${campaign.id}`}
                          className="text-primary underline-offset-4 hover:underline"
                        >
                          查看详情
                        </Link>
                      </TableCell>
                    </TableRow>
                  ))
                ) : (
                  <TableEmpty colSpan={8}>
                    {hasFilter ? (
                      <EmptyState
                        title="没有匹配的 Campaign"
                        description="可以调整筛选条件，或清除筛选查看全部。"
                        action={
                          <Button size="sm" variant="outline" onClick={clearFilters}>
                            清除筛选
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title="还没有 Campaign"
                        description="先创建一个 Campaign，再配置 Ad Groups、Launch Task 与追踪链接。"
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => navigate(`/w/${ws}/campaigns/new`)}>
                              新建 Campaign
                            </Button>
                          ) : undefined
                        }
                      />
                    )}
                  </TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
          {list ? (
            <Pagination
              page={currentPage}
              size={currentSize}
              total={total}
              totalPages={totalPages}
              onPageChange={(nextPage) => setQuery({ page: String(nextPage) })}
              onSizeChange={(nextSize) => setQuery({ size: String(nextSize), page: null })}
            />
          ) : null}
        </>
      )}
    </div>
  );
}
