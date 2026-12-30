import { useState } from 'react';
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
import { LoadingState } from '@/components/feedback/LoadingState';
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
      setArchiveError(isApiError(error) ? error.message : '归档失败，请稍后重试');
    } finally {
      setArchiving(false);
    }
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 className="text-lg font-semibold">佣金规则</h2>
          <p className="text-sm text-muted-foreground">
            规则只存与校验（不计算）；同一 Offer 的 ACTIVE 规则生效期间不可重叠。
          </p>
        </div>
        {canManage ? (
          <Button
            disabled={offerArchived}
            title={offerArchived ? 'Offer 已归档，不能新建佣金规则' : undefined}
            onClick={() => setShowCreate((value) => !value)}
          >
            {showCreate ? '收起新建表单' : '新建规则'}
          </Button>
        ) : null}
      </div>

      {offerArchived && canManage ? (
        <p className="text-xs text-muted-foreground">Offer 已归档，不能新建佣金规则。</p>
      ) : null}

      {showCreate && canManage && !offerArchived ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h3 className="text-base font-semibold">新建佣金规则</h3>
            </CardTitle>
          </CardHeader>
          <CardContent>
            <RuleForm
              workspaceId={ws}
              offerId={offerId}
              defaultValues={EMPTY_RULE_FORM}
              submitLabel="创建规则"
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
            <span>包含已归档</span>
          </label>
        ) : null}
        {includeArchivedParam && canManage ? (
          <Button
            variant="link"
            size="sm"
            onClick={() => setQuery({ includeArchived: null, page: null })}
          >
            清除筛选
          </Button>
        ) : null}
        {!canManage ? (
          <span className="text-xs text-muted-foreground">只读：归档项仅管理者可见。</span>
        ) : null}
      </div>

      {listQuery.isPending ? <LoadingState label="正在加载佣金规则…" /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载佣金规则失败'}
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
                  <TableHead>类型</TableHead>
                  <TableHead>费率</TableHead>
                  <TableHead>币种</TableHead>
                  <TableHead>生效期</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>版本</TableHead>
                  <TableHead>更新时间</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={8}>
                    {includeArchived ? (
                      <EmptyState
                        title="没有符合条件的结果"
                        description="可以清除「包含已归档」后重试。"
                        action={
                          <Button
                            size="sm"
                            variant="outline"
                            onClick={() => setQuery({ includeArchived: null, page: null })}
                          >
                            清除筛选
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title="还没有佣金规则"
                        description="为这个 Offer 添加第一条佣金规则（百分比 / 固定金额 / 阶梯百分比）。"
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              新建规则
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
                        {rule.effectiveFrom} ~ {rule.effectiveTo ?? '长期'}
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
                            查看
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
                              归档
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
        title="归档佣金规则？"
        description="归档后该规则进入终态（不可恢复），不再参与后续计算；历史数据仍保留。"
        confirmLabel="归档"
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
