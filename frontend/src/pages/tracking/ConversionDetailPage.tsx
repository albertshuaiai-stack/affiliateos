import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getConversion, rematchConversions } from '@/api/tracking';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
import { StatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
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
import { attributionLevelLabel, formatInstant, moneyText } from '@/features/tracking/options';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';

/** 转化详情（4.6，`/tracking/conversions/:id`）：基本信息 + 当前归因 + 状态历史 + 重新归因（tracking:manage）。 */
export function ConversionDetailPage() {
  const { t } = useI18n();
  const { ws = '', conversionId = '' } = useParams<{ ws: string; conversionId: string }>();
  const canManage = useCan('tracking:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [rematching, setRematching] = useState(false);
  const [rematchError, setRematchError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: queryKeys.tracking.conversion(ws, conversionId),
    queryFn: () => getConversion(ws, conversionId),
    enabled: ws.length > 0 && conversionId.length > 0,
  });

  if (query.isPending) return <PageSkeleton label={t('tracking.conversions.loading')} />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title={t('tracking.detail.notFoundTitle')}
          description={t('tracking.detail.notFoundDesc')}
          backTo={`/w/${ws}/tracking/conversions`}
          backLabel={t('tracking.detail.back')}
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : t('tracking.detail.loadFailed')}
        code={isApiError(error) ? error.code : undefined}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const { conversion, currentAttribution, statusHistory } = query.data;

  const doRematch = async () => {
    setRematching(true);
    setRematchError(null);
    try {
      const result = await rematchConversions(ws, { conversionIds: [conversion.id] });
      await queryClient.invalidateQueries({ queryKey: queryKeys.tracking.all(ws) });
      toast.success(
        t('tracking.detail.rematchDone', {
          tried: result.tried,
          matched: result.matched,
          unmatched: result.unmatched,
        }),
      );
      setConfirmOpen(false);
    } catch (error) {
      setRematchError(isApiError(error) ? error.message : t('tracking.detail.rematchFailed'));
    } finally {
      setRematching(false);
    }
  };

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/tracking/conversions`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('tracking.detail.backArrow')}
      </Link>

      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-lg font-semibold">
              {t('tracking.detail.title', { id: conversion.externalConversionId })}
            </h2>
            <StatusBadge status={conversion.status} />
            {conversion.isTest ? (
              <span className="rounded bg-warning-soft px-1.5 py-0.5 text-xs text-warning-foreground">
                {t('tracking.conversions.field.isTest')}
              </span>
            ) : null}
          </div>
          <p className="text-xs text-muted-foreground">
            {t('tracking.detail.lastUpdatedPrefix')}
            {formatDateTime(conversion.updatedAt)}
            {t('tracking.detail.attrVersionPrefix')}v{conversion.attributionVersion}
          </p>
        </div>
        {canManage ? (
          <Button
            size="sm"
            variant="outline"
            onClick={() => {
              setRematchError(null);
              setConfirmOpen(true);
            }}
          >
            {t('tracking.detail.rematch')}
          </Button>
        ) : null}
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h3 className="text-base font-semibold">{t('affiliate.offer.basic.title')}</h3>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.detail.field.externalOrderId')}
              </div>
              <div>{textOrDash(conversion.externalOrderId)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">{t('tracking.detail.field.account')}</div>
              <div>
                {textOrDash(conversion.trafficSource)} / {textOrDash(conversion.externalAccountId)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.detail.field.externalCampaign')}
              </div>
              <div>
                {textOrDash(conversion.externalCampaignId)} /{' '}
                {textOrDash(conversion.externalAdgroupId)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.detail.field.externalAdClick')}
              </div>
              <div>
                {textOrDash(conversion.externalAdId)} / {textOrDash(conversion.externalClickId)}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">Campaign</div>
              <div>
                {conversion.campaignId ? (
                  <Link
                    to={`/w/${ws}/campaigns/${conversion.campaignId}`}
                    className="text-primary underline-offset-4 hover:underline"
                  >
                    {conversion.campaignId}
                  </Link>
                ) : (
                  '—'
                )}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">Offer</div>
              <div>
                {conversion.offerId ? (
                  <Link
                    to={`/w/${ws}/affiliate/offers/${conversion.offerId}`}
                    className="text-primary underline-offset-4 hover:underline"
                  >
                    {conversion.offerId}
                  </Link>
                ) : (
                  '—'
                )}
              </div>
            </div>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.detail.field.attributionDate')}
              </div>
              <div>{conversion.campaignLocalDate ?? '—'}</div>
            </div>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.conversions.col.conversionTime')}
              </div>
              <div>{formatInstant(conversion.conversionTime)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">{t('tracking.detail.field.receivedAt')}</div>
              <div>{formatInstant(conversion.receivedAt)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">{t('tracking.detail.field.lastEventAt')}</div>
              <div>{formatInstant(conversion.lastEventAt)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">{t('tracking.conversions.col.amount')}</div>
              <div>{moneyText(conversion.amount, conversion.amountCurrency)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.conversions.col.commission')}
              </div>
              <div>{moneyText(conversion.commissionAmount, conversion.commissionCurrency)}</div>
            </div>
            <div>
              <div className="text-muted-foreground">{t('tracking.detail.field.matchStatus')}</div>
              <StatusBadge status={conversion.matchStatus} />
            </div>
            <div>
              <div className="text-muted-foreground">
                {t('tracking.detail.field.attributionLevel')}
              </div>
              <div>{attributionLevelLabel(conversion.attributionLevel)}</div>
            </div>
          </CardGrid>
          <details className="mt-4 rounded border bg-muted/30 p-2">
            <summary className="cursor-pointer text-xs text-muted-foreground">
              {t('tracking.detail.techInfo1')}
            </summary>
            <div className="mt-2 grid gap-2 text-xs sm:grid-cols-2">
              <div>
                <div className="text-muted-foreground">
                  {t('tracking.detail.field.conversionAccountId')}
                </div>
                <div className="font-mono break-all">
                  {conversion.id} / {conversion.networkAccountId}
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">{t('tracking.detail.field.adGroupId')}</div>
                <div className="font-mono break-all">{textOrDash(conversion.adgroupId)}</div>
              </div>
              <div>
                <div className="text-muted-foreground">
                  {t('tracking.detail.field.methodWindow')}
                </div>
                <div>
                  {textOrDash(conversion.attributionMethod)} /{' '}
                  {textOrDash(conversion.attributionWindow)}
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">
                  {t('tracking.detail.field.modelVersion')}
                </div>
                <div>{textOrDash(conversion.attributionModelVersion)}</div>
              </div>
              <div>
                <div className="text-muted-foreground">{t('tracking.detail.field.eventIds')}</div>
                <div className="font-mono break-all">
                  {textOrDash(conversion.firstWebhookEventId)} /{' '}
                  {textOrDash(conversion.lastWebhookEventId)}
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">{t('affiliate.common.createdAt')}</div>
                <div>{formatDateTime(conversion.createdAt)}</div>
              </div>
            </div>
          </details>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h3 className="text-base font-semibold">{t('tracking.detail.currentAttribution')}</h3>
          </CardTitle>
        </CardHeader>
        <CardContent>
          {currentAttribution ? (
            <>
              <CardGrid>
                <div>
                  <div className="text-muted-foreground">
                    {t('tracking.detail.field.attributionVersion')}
                  </div>
                  <div>
                    v{currentAttribution.attributionVersion}
                    {currentAttribution.isCurrent ? t('campaign.common.currentSuffix') : ''}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">
                    {t('tracking.detail.field.attributionLevel')}
                  </div>
                  <div>{attributionLevelLabel(currentAttribution.attributionLevel)}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">
                    {t('tracking.detail.field.attributionStatus')}
                  </div>
                  <StatusBadge status={currentAttribution.attributionStatus} />
                </div>
                <div>
                  <div className="text-muted-foreground">
                    {t('tracking.detail.field.methodWindow')}
                  </div>
                  <div>
                    {textOrDash(currentAttribution.attributionMethod)} /{' '}
                    {textOrDash(currentAttribution.attributionWindow)}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">{t('tracking.detail.field.versions')}</div>
                  <div>
                    {textOrDash(currentAttribution.attributionModelVersion)} /{' '}
                    {textOrDash(currentAttribution.ruleVersion)}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">
                    {t('tracking.detail.field.matchedAt')}
                  </div>
                  <div>{formatInstant(currentAttribution.matchedAt)}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">Campaign</div>
                  <div>
                    {currentAttribution.campaignId ? (
                      <Link
                        to={`/w/${ws}/campaigns/${currentAttribution.campaignId}`}
                        className="text-primary underline-offset-4 hover:underline"
                      >
                        {currentAttribution.campaignId}
                      </Link>
                    ) : (
                      '—'
                    )}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">Offer</div>
                  <div>
                    {currentAttribution.offerId ? (
                      <Link
                        to={`/w/${ws}/affiliate/offers/${currentAttribution.offerId}`}
                        className="text-primary underline-offset-4 hover:underline"
                      >
                        {currentAttribution.offerId}
                      </Link>
                    ) : (
                      '—'
                    )}
                  </div>
                </div>
              </CardGrid>
              <details className="mt-4 rounded border bg-muted/30 p-2">
                <summary className="cursor-pointer text-xs text-muted-foreground">
                  {t('tracking.detail.techInfo2')}
                </summary>
                <div className="mt-2 grid gap-2 text-xs sm:grid-cols-2">
                  <div>
                    <div className="text-muted-foreground">
                      {t('tracking.detail.field.recordAdGroupId')}
                    </div>
                    <div className="font-mono break-all">
                      {currentAttribution.id} / {textOrDash(currentAttribution.adgroupId)}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">
                      {t('tracking.detail.field.internalAdId')}
                    </div>
                    <div className="font-mono break-all">
                      {textOrDash(currentAttribution.internalAdId)}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">
                      {t('tracking.detail.field.rawSubids')}
                    </div>
                    <div className="font-mono break-all">
                      {textOrDash(currentAttribution.rawSubid)} /{' '}
                      {textOrDash(currentAttribution.rawSubid2)}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">
                      {t('tracking.detail.field.externalChain')}
                    </div>
                    <div className="font-mono break-all">
                      {[
                        currentAttribution.externalCampaignId,
                        currentAttribution.externalAdgroupId,
                        currentAttribution.externalAdId,
                        currentAttribution.externalClickId,
                      ]
                        .filter(Boolean)
                        .join(' / ') || '—'}
                    </div>
                  </div>
                  <div>
                    <div className="text-muted-foreground">{t('affiliate.common.createdAt')}</div>
                    <div>{formatDateTime(currentAttribution.createdAt)}</div>
                  </div>
                </div>
              </details>
            </>
          ) : (
            <p className="text-sm text-muted-foreground">{t('tracking.detail.emptyAttribution')}</p>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h3 className="text-base font-semibold">{t('tracking.detail.statusHistory')}</h3>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('tracking.detail.col.fromStatus')}</TableHead>
                  <TableHead>{t('tracking.detail.col.toStatus')}</TableHead>
                  <TableHead>{t('tracking.detail.col.reason')}</TableHead>
                  <TableHead>{t('tracking.detail.col.sourceEvent')}</TableHead>
                  <TableHead>{t('tracking.detail.col.occurredAt')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {statusHistory.length > 0 ? (
                  statusHistory.map((item) => (
                    <TableRow key={item.id}>
                      <TableCell>
                        {item.fromStatus ? <StatusBadge status={item.fromStatus} /> : '—'}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={item.toStatus} />
                      </TableCell>
                      <TableCell>{textOrDash(item.reason)}</TableCell>
                      <TableCell className="font-mono text-xs break-all">
                        {textOrDash(item.sourceWebhookEventId)}
                      </TableCell>
                      <TableCell className="whitespace-nowrap">
                        {formatInstant(item.occurredAt)}
                      </TableCell>
                    </TableRow>
                  ))
                ) : (
                  <TableEmpty colSpan={5}>{t('tracking.detail.emptyHistory')}</TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
        </CardContent>
      </Card>

      <ConfirmDialog
        open={confirmOpen}
        title={t('tracking.detail.rematchTitle')}
        description={t('tracking.detail.rematchDesc')}
        confirmLabel={t('tracking.detail.rematch')}
        danger={false}
        acknowledge={false}
        pending={rematching}
        error={rematchError}
        onCancel={() => {
          if (rematching) return;
          setConfirmOpen(false);
          setRematchError(null);
        }}
        onConfirm={() => {
          void doRematch();
        }}
      />
    </div>
  );
}
