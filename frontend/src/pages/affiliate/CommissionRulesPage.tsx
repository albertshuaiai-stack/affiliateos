import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  archiveCommissionRule,
  getOffer,
  listCommissionRules,
  type CommissionRule,
} from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { Pagination } from '@/components/Pagination';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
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
import { ruleTypeLabel } from '@/features/affiliate/options';
import { formatRuleRate } from '@/features/affiliate/payloads';
import { RuleForm } from '@/features/affiliate/RuleForm';
import type { CommissionRuleValues } from '@/features/affiliate/schemas';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const EMPTY_RULE_FORM: CommissionRuleValues = {
  ruleType: 'PERCENTAGE',
  rate: '',
  currency: '',
  effectiveFrom: '',
  effectiveTo: '',
  tiers: [],
};

/** Offer 详情 · 佣金规则 Tab（4.3）：分页 + includeArchived（管理者）+ 新建（含 tiers）/归档（affiliate:manage）。 */
export function CommissionRulesPage() {
  const { t } = useI18n();
  const { ws = '', offerId = '' } = useParams<{ ws: string; offerId: string }>();
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const includeArchivedParam = params.get('includeArchived') === '1';
  const canManage = useCan('affiliate:manage');
  const includeArchived = canManage && includeArchivedParam;
  const queryClient = useQueryClient();
  const [showCreate, setShowCreate] = useState(false);
  const [archiveTarget, setArchiveTarget] = useState<CommissionRule | null>(null);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);

  const offerQuery = useQuery({
    queryKey: queryKeys.affiliate.offer(ws, offerId),
    queryFn: () => getOffer(ws, offerId),
  });
  const listQuery = useQuery({
    queryKey: queryKeys.affiliate.commissionRules(ws, offerId, { page, size, includeArchived }),
    queryFn: () => listCommissionRules(ws, offerId, { page, size, includeArchived }),
    placeholderData: keepPreviousData,
  });
  const offerArchived = offerQuery.data?.status === 'ARCHIVED';

  async function handleArchive(): Promise<void> {
    if (!archiveTarget) return;
    setArchiving(true);
    setArchiveError(null);
    try {
      await archiveCommissionRule(ws, archiveTarget.id);
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(ws) });
      setArchiveTarget(null);
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : t('affiliate.common.archiveFailed'));
    } finally {
      setArchiving(false);
    }
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold">{t('affiliate.rules.title')}</h2>
          <p className="text-sm text-muted-foreground">{t('affiliate.rules.desc')}</p>
        </div>
        {canManage ? (
          <Button
            disabled={offerArchived}
            title={offerArchived ? t('affiliate.rules.offerArchived') : undefined}
            onClick={() => setShowCreate((value) => !value)}
          >
            {showCreate ? t('affiliate.common.collapseForm') : t('affiliate.rules.new')}
          </Button>
        ) : null}
      </div>

      {offerArchived && canManage ? (
        <p className="text-xs text-muted-foreground">{t('affiliate.rules.offerArchivedNote')}</p>
      ) : null}

      {showCreate && canManage && !offerArchived ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h3 className="text-base font-semibold">{t('affiliate.rules.createTitle')}</h3>
            </CardTitle>
          </CardHeader>
          <CardContent>
            <RuleForm
              workspaceId={ws}
              offerId={offerId}
              defaultValues={EMPTY_RULE_FORM}
              submitLabel={t('affiliate.rules.submit')}
              onSaved={() => setShowCreate(false)}
              onCancel={() => setShowCreate(false)}
            />
          </CardContent>
        </Card>
      ) : null}

      <div className="flex flex-wrap items-center gap-3">
        {canManage ? (
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              className="size-4"
              checked={includeArchivedParam}
              onChange={(event) =>
                setQuery({ includeArchived: event.target.checked ? '1' : null, page: null })
              }
            />
            <span>{t('affiliate.common.includeArchived')}</span>
          </label>
        ) : null}
        {includeArchivedParam && canManage ? (
          <Button
            variant="link"
            size="sm"
            onClick={() => setQuery({ includeArchived: null, page: null })}
          >
            {t('affiliate.common.clearFilter')}
          </Button>
        ) : null}
        {!canManage ? (
          <span className="text-xs text-muted-foreground">
            {t('affiliate.common.readOnlyArchived')}
          </span>
        ) : null}
      </div>

      {listQuery.isPending ? <PageSkeleton label={t('affiliate.rule.loading')} /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={
            isApiError(listQuery.error) ? listQuery.error.message : t('affiliate.rule.loadFailed')
          }
          onRetry={() => {
            void listQuery.refetch();
          }}
        />
      ) : null}

      {listQuery.isSuccess ? (
        <>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('affiliate.rules.col.type')}</TableHead>
                  <TableHead>{t('affiliate.rules.col.rate')}</TableHead>
                  <TableHead>{t('affiliate.offer.field.currency')}</TableHead>
                  <TableHead>{t('affiliate.rules.col.effectivePeriod')}</TableHead>
                  <TableHead>{t('affiliate.common.status')}</TableHead>
                  <TableHead>{t('affiliate.rules.col.version')}</TableHead>
                  <TableHead>{t('affiliate.common.updatedAt')}</TableHead>
                  <TableHead>{t('affiliate.common.actions')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={8}>
                    {includeArchived ? (
                      <EmptyState
                        title={t('affiliate.common.emptyFilteredTitle')}
                        description={t('affiliate.rules.emptyFilteredDesc')}
                        action={
                          <Button
                            size="sm"
                            variant="outline"
                            onClick={() => setQuery({ includeArchived: null, page: null })}
                          >
                            {t('affiliate.common.clearFilter')}
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title={t('affiliate.rules.emptyTitle')}
                        description={t('affiliate.rules.emptyDesc')}
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              {t('affiliate.rules.new')}
                            </Button>
                          ) : undefined
                        }
                      />
                    )}
                  </TableEmpty>
                ) : (
                  listQuery.data.items.map((rule) => (
                    <TableRow key={rule.id}>
                      <TableCell>
                        <span className="text-sm">{ruleTypeLabel(rule.ruleType)}</span>
                        <span className="ml-1 font-mono text-xs text-muted-foreground">
                          {rule.ruleType}
                        </span>
                      </TableCell>
                      <TableCell className="max-w-[280px] text-xs">
                        {formatRuleRate(rule)}
                      </TableCell>
                      <TableCell>{rule.currency}</TableCell>
                      <TableCell className="text-xs whitespace-nowrap">
                        {rule.effectiveFrom} ~ {rule.effectiveTo ?? t('affiliate.rule.longTerm')}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={rule.status} />
                      </TableCell>
                      <TableCell className="text-xs">v{rule.version}</TableCell>
                      <TableCell className="text-xs whitespace-nowrap">
                        {formatDateTime(rule.updatedAt)}
                      </TableCell>
                      <TableCell>
                        <div className="flex items-center gap-2">
                          <Link
                            to={`/w/${ws}/affiliate/commission-rules/${rule.id}`}
                            className="text-sm text-primary underline-offset-4 hover:underline"
                          >
                            {t('affiliate.common.view')}
                          </Link>
                          {canManage && rule.status === 'ACTIVE' ? (
                            <Button
                              variant="ghost"
                              size="sm"
                              onClick={() => {
                                setArchiveError(null);
                                setArchiveTarget(rule);
                              }}
                            >
                              {t('affiliate.common.archive')}
                            </Button>
                          ) : null}
                        </div>
                      </TableCell>
                    </TableRow>
                  ))
                )}
              </TableBody>
            </Table>
          </TableWrapper>
          <Pagination
            page={listQuery.data.page ?? page}
            size={listQuery.data.size ?? size}
            total={listQuery.data.total ?? 0}
            totalPages={Math.max(
              1,
              Math.ceil((listQuery.data.total ?? 0) / (listQuery.data.size ?? size)),
            )}
            onPageChange={(nextPage) => setQuery({ page: String(nextPage) })}
            onSizeChange={(nextSize) => setQuery({ size: String(nextSize), page: null })}
          />
        </>
      ) : null}

      <ConfirmDialog
        open={archiveTarget !== null}
        title={t('affiliate.rule.archiveConfirm.title')}
        description={t('affiliate.rule.archiveConfirm.desc')}
        confirmLabel={t('affiliate.common.archive')}
        pending={archiving}
        error={archiveError}
        onConfirm={() => {
          void handleArchive();
        }}
        onCancel={() => {
          if (!archiving) {
            setArchiveTarget(null);
            setArchiveError(null);
          }
        }}
      />
    </div>
  );
}
