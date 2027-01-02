import { useEffect, useState, type FormEvent } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { listOffers } from '@/api/affiliate';
import { listCampaigns } from '@/api/campaigns';
import { listConversions } from '@/api/tracking';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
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
  const { t } = useI18n();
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
        <p className="text-sm text-muted-foreground">{t('tracking.conversions.desc')}</p>
      </div>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={applyFilters} className="flex flex-wrap items-end gap-3">
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('tracking.conversions.field.dateFrom')}
              </span>
              <Input
                aria-label={t('tracking.conversions.aria.dateFrom')}
                type="date"
                className="h-8 w-36"
                value={draft.dateFrom}
                onChange={(event) => setDraft({ ...draft, dateFrom: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('tracking.conversions.field.dateTo')}
              </span>
              <Input
                aria-label={t('tracking.conversions.aria.dateTo')}
                type="date"
                className="h-8 w-36"
                value={draft.dateTo}
                onChange={(event) => setDraft({ ...draft, dateTo: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('campaign.common.status')}</span>
              <Select
                aria-label={t('tracking.conversions.aria.status')}
                className="h-8 w-32"
                value={draft.status}
                onChange={(event) => setDraft({ ...draft, status: event.target.value })}
              >
                <option value="">{t('campaign.common.all')}</option>
                {CONVERSION_STATUSES.map((option) => (
                  <option key={option} value={option}>
                    {statusBadgeText(option)}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('tracking.conversions.field.matchStatus')}
              </span>
              <Select
                aria-label={t('tracking.conversions.aria.matchStatus')}
                className="h-8 w-32"
                value={draft.matchStatus}
                onChange={(event) => setDraft({ ...draft, matchStatus: event.target.value })}
              >
                <option value="">{t('campaign.common.all')}</option>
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
                aria-label={t('tracking.conversions.aria.offer')}
                className="h-8 w-48"
                value={draft.offerId}
                onChange={(event) => setDraft({ ...draft, offerId: event.target.value })}
              >
                <option value="">{t('campaign.common.all')}</option>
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
                aria-label={t('tracking.conversions.aria.campaign')}
                className="h-8 w-48"
                value={draft.campaignId}
                onChange={(event) => setDraft({ ...draft, campaignId: event.target.value })}
              >
                <option value="">{t('campaign.common.all')}</option>
                {campaigns.map((campaign) => (
                  <option key={campaign.id} value={campaign.id}>
                    {campaign.name}
                  </option>
                ))}
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('tracking.conversions.field.isTest')}
              </span>
              <Select
                aria-label={t('tracking.conversions.aria.isTest')}
                className="h-8 w-36"
                value={draft.isTest}
                onChange={(event) => setDraft({ ...draft, isTest: event.target.value })}
              >
                <option value="false">{t('tracking.conversions.isTest.exclude')}</option>
                <option value="true">{t('tracking.conversions.isTest.only')}</option>
                <option value="">{t('campaign.common.all')}</option>
              </Select>
            </label>
            <Button type="submit" size="sm">
              {t('analytics.common.apply')}
            </Button>
            {hasFilter ? (
              <Button type="button" size="sm" variant="outline" onClick={clearFilters}>
                {t('analytics.common.clear')}
              </Button>
            ) : null}
          </form>
        </CardContent>
      </Card>

      {listQuery.isPending ? (
        <PageSkeleton label={t('tracking.conversions.loading')} />
      ) : listQuery.isError ? (
        <ErrorState
          message={
            isApiError(listQuery.error)
              ? listQuery.error.message
              : t('tracking.conversions.loadFailed')
          }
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
                  <TableHead>{t('tracking.conversions.col.attributionDate')}</TableHead>
                  <TableHead>{t('tracking.conversions.col.conversionTime')}</TableHead>
                  <TableHead>{t('tracking.conversions.col.ids')}</TableHead>
                  <TableHead>{t('tracking.conversions.col.account')}</TableHead>
                  <TableHead>{t('campaign.common.status')}</TableHead>
                  <TableHead>{t('tracking.conversions.col.matchAttribution')}</TableHead>
                  <TableHead>Campaign / Offer</TableHead>
                  <TableHead>{t('tracking.conversions.col.commission')}</TableHead>
                  <TableHead>{t('tracking.conversions.col.amount')}</TableHead>
                  <TableHead>{t('affiliate.rule.field.version')}</TableHead>
                  <TableHead>{t('campaign.common.updatedAt')}</TableHead>
                  <TableHead>{t('campaign.common.actions')}</TableHead>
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
                            {t('tracking.conversions.badge.test')}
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
                          {t('campaign.common.viewDetail')}
                        </Link>
                      </TableCell>
                    </TableRow>
                  ))
                ) : (
                  <TableEmpty colSpan={12}>
                    {hasFilter ? (
                      <EmptyState
                        title={t('tracking.conversions.emptyFilteredTitle')}
                        description={t('tracking.conversions.emptyFilteredDesc')}
                        action={
                          <Button size="sm" variant="outline" onClick={clearFilters}>
                            {t('analytics.common.clear')}
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title={t('tracking.conversions.emptyTitle')}
                        description={t('tracking.conversions.emptyDesc')}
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
              {t('campaign.launch.refresh')}
            </Button>
          </div>
        </>
      )}
    </div>
  );
}
