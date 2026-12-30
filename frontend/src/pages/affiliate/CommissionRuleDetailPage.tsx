import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { archiveCommissionRule, getCommissionRule } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { MissingResource } from '@/components/feedback/MissingResource';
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

/** 佣金规则详情（4.3）：只读信息 + 编辑（PUT）/归档（POST archive）；作者：affiliate:manage。 */
export function CommissionRuleDetailPage() {
  const { ws = '', ruleId = '' } = useParams<{ ws: string; ruleId: string }>();
  const canManage = useCan('affiliate:manage');
  const queryClient = useQueryClient();
  const query = useQuery({
    queryKey: queryKeys.affiliate.commissionRule(ws, ruleId),
    queryFn: () => getCommissionRule(ws, ruleId),
  });
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  if (query.isPending) return <LoadingState label="正在加载佣金规则…" />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title="佣金规则不存在或已无权访问"
          description="该规则可能不存在，或你没有访问权限。"
          backTo={`/w/${ws}/affiliate/offers`}
          backLabel="返回 Offers"
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载佣金规则失败'}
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
      setNotice('已归档（终态，不可恢复）。');
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : '归档失败，请稍后重试');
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
        ← 返回该 Offer 的佣金规则
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">佣金规则</h1>
        <StatusBadge status={rule.status} />
        <span className="text-sm">{ruleTypeLabel(rule.ruleType)}</span>
        <span className="font-mono text-xs text-muted-foreground">{rule.ruleType}</span>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">基本信息</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">Offer ID</dt>
              <dd className="font-mono text-xs">{rule.offerId}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">费率</dt>
              <dd>{formatRuleRate(rule)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">币种</dt>
              <dd>{rule.currency}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">生效日期</dt>
              <dd>{rule.effectiveFrom}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">结束日期</dt>
              <dd>{rule.effectiveTo ?? '长期'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">版本</dt>
              <dd>v{rule.version}</dd>
            </div>
            {rule.ruleType === 'TIERED_PERCENTAGE' ? (
              <div className="sm:col-span-2 lg:col-span-3">
                <dt className="text-xs text-muted-foreground">阶梯（{rule.tiers.length} 档）</dt>
                <dd className="text-xs">{formatTiers(rule.tiers)}</dd>
              </div>
            ) : null}
            <div>
              <dt className="text-xs text-muted-foreground">来源</dt>
              <dd>{textOrDash(rule.source)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">外部规则 ID</dt>
              <dd className="font-mono text-xs">{textOrDash(rule.externalRuleId)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">规则 ID</dt>
              <dd className="font-mono text-xs">{rule.id}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">创建时间</dt>
              <dd className="text-xs">{formatDateTime(rule.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">更新时间</dt>
              <dd className="text-xs">{formatDateTime(rule.updatedAt)}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage && active ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">编辑规则</h2>
            </CardTitle>
          </CardHeader>
          <CardContent>
            <RuleForm
              workspaceId={ws}
              offerId={rule.offerId}
              ruleId={rule.id}
              defaultValues={toRuleFormValues(rule)}
              submitLabel="保存"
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
                归档规则
              </Button>
            </div>
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {active
            ? '只读：你没有 affiliate:manage 权限，不能编辑该规则。'
            : '已归档（终态，不可编辑/恢复）。'}
        </p>
      )}

      {notice ? (
        <p role="status" className="text-sm text-muted-foreground">
          {notice}
        </p>
      ) : null}

      <ConfirmDialog
        open={confirmOpen}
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
            setConfirmOpen(false);
            setArchiveError(null);
          }
        }}
      />
    </div>
  );
}
