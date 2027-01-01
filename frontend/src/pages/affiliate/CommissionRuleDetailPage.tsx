import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { archiveCommissionRule, getCommissionRule } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { ruleTypeLabel } from '@/features/affiliate/options';
import { formatRuleRate, formatTiers, toRuleFormValues } from '@/features/affiliate/payloads';
import { RuleForm } from '@/features/affiliate/RuleForm';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { useI18n } from '@/i18n/useI18n';

/** 佣金规则详情（4.3）：只读信息 + 编辑（PUT）/归档（POST archive）；作者：affiliate:manage。 */
export function CommissionRuleDetailPage() {
  const { t } = useI18n();
  const { ws = '', ruleId = '' } = useParams<{ ws: string; ruleId: string }>();
  const canManage = useCan('affiliate:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const query = useQuery({
    queryKey: queryKeys.affiliate.commissionRule(ws, ruleId),
    queryFn: () => getCommissionRule(ws, ruleId),
  });
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);

  if (query.isPending) return <PageSkeleton label={t('affiliate.rule.loading')} />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title={t('affiliate.rule.notFoundTitle')}
          description={t('affiliate.rule.notFoundDesc')}
          backTo={`/w/${ws}/affiliate/offers`}
          backLabel={t('affiliate.offer.backOffers')}
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : t('affiliate.rule.loadFailed')}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const rule = query.data;
  const active = rule.status === 'ACTIVE';

  async function handleArchive(): Promise<void> {
    setArchiving(true);
    setArchiveError(null);
    try {
      await archiveCommissionRule(ws, ruleId);
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(ws) });
      setConfirmOpen(false);
      toast.success(t('affiliate.rule.archivedToast'));
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : t('affiliate.rule.archiveFailed'));
    } finally {
      setArchiving(false);
    }
  }

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/affiliate/offers/${rule.offerId}/commission-rules`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('affiliate.rule.back')}
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">{t('affiliate.rule.title')}</h1>
        <StatusBadge status={rule.status} />
        <span className="text-sm">{ruleTypeLabel(rule.ruleType)}</span>
        <span className="font-mono text-xs text-muted-foreground">{rule.ruleType}</span>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('affiliate.rule.basic.title')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">Offer ID</dt>
              <dd className="font-mono text-xs">{rule.offerId}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.rule.field.rate')}</dt>
              <dd>{formatRuleRate(rule)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.rule.field.currency')}
              </dt>
              <dd>{rule.currency}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.rule.field.effectiveFrom')}
              </dt>
              <dd>{rule.effectiveFrom}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.rule.field.effectiveTo')}
              </dt>
              <dd>{rule.effectiveTo ?? t('affiliate.rule.longTerm')}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.rule.field.version')}</dt>
              <dd>v{rule.version}</dd>
            </div>
            {rule.ruleType === 'TIERED_PERCENTAGE' ? (
              <div className="sm:col-span-2 lg:col-span-3">
                <dt className="text-xs text-muted-foreground">
                  {t('affiliate.rule.field.tiers', { n: rule.tiers.length })}
                </dt>
                <dd className="text-xs">{formatTiers(rule.tiers)}</dd>
              </div>
            ) : null}
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.rule.field.source')}</dt>
              <dd>{textOrDash(rule.source)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.rule.field.externalRuleId')}
              </dt>
              <dd className="font-mono text-xs">{textOrDash(rule.externalRuleId)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.rule.field.ruleId')}</dt>
              <dd className="font-mono text-xs">{rule.id}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.rule.field.createdAt')}
              </dt>
              <dd className="text-xs">{formatDateTime(rule.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.rule.field.updatedAt')}
              </dt>
              <dd className="text-xs">{formatDateTime(rule.updatedAt)}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage && active ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">{t('affiliate.rule.edit.title')}</h2>
            </CardTitle>
          </CardHeader>
          <CardContent>
            <RuleForm
              workspaceId={ws}
              offerId={rule.offerId}
              ruleId={rule.id}
              defaultValues={toRuleFormValues(rule)}
              submitLabel={t('affiliate.offer.save')}
            />
            <div className="mt-4 border-t pt-4">
              <Button
                type="button"
                variant="destructive"
                onClick={() => {
                  setArchiveError(null);
                  setConfirmOpen(true);
                }}
              >
                {t('affiliate.rule.archive')}
              </Button>
            </div>
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {active ? t('affiliate.rule.readOnly') : t('affiliate.rule.archivedNote')}
        </p>
      )}

      <ConfirmDialog
        open={confirmOpen}
        title={t('affiliate.rule.archiveConfirm.title')}
        description={t('affiliate.rule.archiveConfirm.desc')}
        confirmLabel={t('affiliate.rule.archiveConfirm.confirmLabel')}
        pending={archiving}
        error={archiveError}
        onConfirm={() => {
          void handleArchive();
        }}
        onCancel={() => {
          if (!archiving) {
            setConfirmOpen(false);
            setArchiveError(null);
          }
        }}
      />
    </div>
  );
}
