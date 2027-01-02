import { useEffect, useState, type FormEvent } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listOffers } from '@/api/affiliate';
import { listCampaigns } from '@/api/campaigns';
import { listReconciliation } from '@/api/tracking';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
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
  countText,
  defaultDateRange,
  formatInstant,
  metricText,
  moneyText,
} from '@/features/tracking/options';
import { queryKeys } from '@/lib/queryKeys';
import { statusBadgeText } from '@/lib/statusLabels';
import { useUrlQuery } from '@/lib/url-state';

interface FilterDraft {
  dateFrom: string;
  dateTo: string;
  offerId: string;
  campaignId: string;
  asOf: string;
}

/**
 * 对账快照（4.6，`/tracking/reconciliation`，只读）：
 * 按「日期范围」（必填，默认最近 7 天）+ 可选 Offer / Campaign / as_of 查询每日花费与佣金核对记录；
 * 指标（ROAS/EPC/CPA/转化率）直接展示接口返回值，不在前端回算。
 */
export function ReconciliationPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const defaults = defaultDateRange();
  const dateFrom = params.get('dateFrom') ?? defaults.dateFrom;
  const dateTo = params.get('dateTo') ?? defaults.dateTo;
  const offerId = params.get('offerId') ?? '';
  const campaignId = params.get('campaignId') ?? '';
  const asOf = params.get('asOf') ?? '';

  const [draft, setDraft] = useState<FilterDraft>({ dateFrom, dateTo, offerId, campaignId, asOf });
  useEffect(() => {
    setDraft({
      dateFrom: params.get('dateFrom') ?? defaults.dateFrom,
      dateTo: params.get('dateTo') ?? defaults.dateTo,
      offerId: params.get('offerId') ?? '',
      campaignId: params.get('campaignId') ?? '',
      asOf: params.get('asOf') ?? '',
    });
    // 仅跟随 URL 参数变化
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [params]);

  const reconcileQuery = useQuery({
    queryKey: queryKeys.tracking.reconciliation(ws, {
      dateFrom,
      dateTo,
      offerId,
      campaignId,
      asOf,
    }),
    queryFn: () =>
      listReconciliation(ws, {
        dateFrom,
        dateTo,
        offerId: offerId || undefined,
        campaignId: campaignId || undefined,
        asOf: asOf || undefined,
      }),
    enabled: ws.length > 0 && dateFrom !== '' && dateTo !== '',
  });

  const offersQuery = useQuery({
    queryKey: queryKeys.affiliate.offers(ws, { page: 0, size: 100, reconcilePicker: true }),
    queryFn: () => listOffers(ws, { page: 0, size: 100 }),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });
  const campaignsQuery = useQuery({
    queryKey: queryKeys.campaigns.list(ws, { page: 0, size: 100, reconcilePicker: true }),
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
      offerId: draft.offerId || null,
      campaignId: draft.campaignId || null,
      asOf: draft.asOf.trim() || null,
    });
  };

  const clearFilters = () => {
    setQuery({
      dateFrom: null,
      dateTo: null,
      offerId: null,
      campaignId: null,
      asOf: null,
    });
  };

  const hasFilter =
    params.get('dateFrom') !== null ||
    params.get('dateTo') !== null ||
    offerId !== '' ||
    campaignId !== '' ||
    asOf !== '';

  const records = reconcileQuery.data;

  return (
    <div className="space-y-4">
      <p className="text-sm text-muted-foreground">{t('tracking.recon.desc')}</p>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={applyFilters} className="flex flex-wrap items-end gap-3">
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('tracking.recon.field.dateFrom')}
              </span>
              <Input
                aria-label={t('tracking.recon.aria.dateFrom')}
                type="date"
                className="h-8 w-36"
                value={draft.dateFrom}
                onChange={(event) => setDraft({ ...draft, dateFrom: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('tracking.recon.field.dateTo')}
              </span>
              <Input
                aria-label={t('tracking.recon.aria.dateTo')}
                type="date"
                className="h-8 w-36"
                value={draft.dateTo}
                onChange={(event) => setDraft({ ...draft, dateTo: event.target.value })}
              />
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
                {t('tracking.recon.field.asOf')}
              </span>
              <Input
                aria-label={t('tracking.recon.aria.asOf')}
                className="h-8 w-56"
                placeholder={t('tracking.recon.asOfPlaceholder')}
                value={draft.asOf}
                onChange={(event) => setDraft({ ...draft, asOf: event.target.value })}
              />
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

      {reconcileQuery.isPending ? (
        <PageSkeleton label={t('tracking.recon.loading')} />
      ) : reconcileQuery.isError ? (
        <ErrorState
          message={
            isApiError(reconcileQuery.error)
              ? reconcileQuery.error.message
              : t('tracking.recon.loadFailed')
          }
          code={isApiError(reconcileQuery.error) ? reconcileQuery.error.code : undefined}
          onRetry={() => {
            void reconcileQuery.refetch();
          }}
        />
      ) : (
        <>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('tracking.recon.col.date')}</TableHead>
                  <TableHead>{t('tracking.recon.col.account')}</TableHead>
                  <TableHead>Campaign / Offer</TableHead>
                  <TableHead>{t('tracking.recon.col.cost')}</TableHead>
                  <TableHead>{t('tracking.recon.col.clicksImpressions')}</TableHead>
                  <TableHead>{t('tracking.recon.col.conversions')}</TableHead>
                  <TableHead>{t('tracking.recon.col.commissionApproved')}</TableHead>
                  <TableHead>{t('tracking.recon.col.ratios')}</TableHead>
                  <TableHead>{t('campaign.common.status')}</TableHead>
                  <TableHead>{t('tracking.recon.col.flags')}</TableHead>
                  <TableHead>{t('tracking.recon.col.asOf')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {records && records.length > 0 ? (
                  records.map((item, index) => (
                    <TableRow
                      key={`${item.reportDate}-${item.externalCampaignId ?? 'none'}-${item.offerId ?? index}`}
                    >
                      <TableCell className="whitespace-nowrap">{item.reportDate}</TableCell>
                      <TableCell>
                        <div>{item.externalAccountId ?? '—'}</div>
                        <div className="text-xs text-muted-foreground">
                          {item.externalCampaignId ?? '—'}
                          {item.externalAdGroupId ? ` / ${item.externalAdGroupId}` : ''}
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
                        {moneyText(item.costAmount, item.costCurrency)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {countText(item.clicks)} / {countText(item.impressions)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {item.conversionsApproved} / {item.conversionsPending} /{' '}
                        {item.conversionsRejected} / {item.conversionsReversed}
                      </TableCell>
                      <TableCell
                        className="whitespace-nowrap"
                        title={`${t('tracking.recon.tooltip.normalized')}${textMoney(item.commissionApprovedNormalized)}${t('tracking.recon.tooltip.fx')}${
                          item.fxRate ?? '—'
                        }（${item.fxSource ?? '—'}）`}
                      >
                        {moneyText(item.commissionApproved, item.commissionCurrency)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {metricText(item.roas)} / {metricText(item.epc)} / {metricText(item.cpa)} /{' '}
                        {metricText(item.conversionRate)}
                      </TableCell>
                      <TableCell>
                        <div className="flex flex-col gap-0.5">
                          <StatusBadge status={item.status} />
                          <span className="text-xs text-muted-foreground">
                            {t('tracking.recon.dataPrefix')} {statusBadgeText(item.dataState)}
                            {item.completeness
                              ? `${t('tracking.recon.completenessPrefix')} ${statusBadgeText(item.completeness)}`
                              : ''}
                          </span>
                        </div>
                      </TableCell>
                      <TableCell>
                        {item.flags.length === 0 && item.qualityFlags.length === 0 ? (
                          <span className="text-muted-foreground">—</span>
                        ) : (
                          <span
                            className="text-xs"
                            title={`${t('tracking.recon.tooltip.businessFlags')}${item.flags.join(', ') || '—'}${t('tracking.recon.tooltip.qualityFlags')}${
                              item.qualityFlags.join(', ') || '—'
                            }`}
                          >
                            {[...item.flags, ...item.qualityFlags].length}{' '}
                            {t('tracking.recon.itemsUnit')}
                          </span>
                        )}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {formatInstant(item.asOf)}
                      </TableCell>
                    </TableRow>
                  ))
                ) : (
                  <TableEmpty colSpan={11}>
                    {hasFilter ? (
                      <EmptyState
                        title={t('tracking.recon.emptyFilteredTitle')}
                        description={t('tracking.recon.emptyFilteredDesc')}
                        action={
                          <Button size="sm" variant="outline" onClick={clearFilters}>
                            {t('analytics.common.clear')}
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title={t('tracking.recon.emptyTitle')}
                        description={t('tracking.recon.emptyDesc')}
                      />
                    )}
                  </TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
          <div className="flex justify-end">
            <Button
              size="sm"
              variant="outline"
              onClick={() => {
                void reconcileQuery.refetch();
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

function textMoney(value: string | number | null): string {
  if (value === null || value === undefined || value === '') return '—';
  return String(value);
}
