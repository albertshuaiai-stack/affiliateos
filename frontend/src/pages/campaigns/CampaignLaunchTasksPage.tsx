import { useState } from 'react';
import { Link } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createLaunchTask,
  listLaunchTasks,
  listTrafficSourceAccounts,
  type LaunchTask,
} from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Label } from '@/components/ui/label';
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
import { FieldError } from '@/features/campaigns/FieldError';
import { CampaignStatusBadge } from '@/features/campaigns/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useCampaignLayout } from './CampaignLayout';

function LaunchTaskDetail({ task }: { task: LaunchTask }) {
  let payloadText = '—';
  if (task.payload !== null && task.payload !== undefined) {
    try {
      payloadText = JSON.stringify(task.payload, null, 2);
    } catch {
      payloadText = String(task.payload);
    }
  }
  return (
    <TableRow>
      <TableCell colSpan={8} className="bg-muted/30">
        <div className="grid gap-3 text-xs sm:grid-cols-2">
          <div>
            <div className="text-muted-foreground">payloadDigest</div>
            <div className="font-mono break-all">{task.payloadDigest}</div>
          </div>
          <div>
            <div className="text-muted-foreground">approvalId / decisionId</div>
            <div>
              <span>{task.approvalId ?? '未启用'}</span>
              <span> / </span>
              <span>{task.decisionId ?? '未启用'}</span>
            </div>
          </div>
          <div>
            <div className="text-muted-foreground">trafficSourceAccountId</div>
            <div className="font-mono break-all">{task.trafficSourceAccountId}</div>
          </div>
          <div>
            <div className="text-muted-foreground">
              时间（started / finished / leaseUntil / updated）
            </div>
            <div>
              {textOrDash(task.startedAt)} / {textOrDash(task.finishedAt)} /{' '}
              {textOrDash(task.leaseUntil)} / {formatDateTime(task.updatedAt)}
            </div>
          </div>
          <div className="sm:col-span-2">
            <div className="text-muted-foreground">错误信息</div>
            <div>
              {textOrDash(task.errorCategory)} / {textOrDash(task.errorCode)} /{' '}
              {textOrDash(task.errorSummary)}
            </div>
          </div>
          <div className="sm:col-span-2">
            <details className="rounded border bg-muted/30 p-2">
              <summary className="cursor-pointer text-xs text-muted-foreground">
                技术信息（payload / digest / 审批编号）
              </summary>
              <div className="mt-2 text-muted-foreground">payload（只读）</div>
              <pre className="mt-1 max-h-72 overflow-auto rounded border bg-card p-2 font-mono text-[11px] whitespace-pre-wrap">
                {payloadText}
              </pre>
            </details>
          </div>
        </div>
      </TableCell>
    </TableRow>
  );
}

/** Campaign → Launch Tasks Tab（4.4）：列表（含 payload/digest/错误）+ 创建（仅 DRAFT + campaigns:manage）。 */
export function CampaignLaunchTasksPage() {
  const { ws, campaign } = useCampaignLayout();
  const canManage = useCan('campaigns:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [accountId, setAccountId] = useState('');
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const [expandedId, setExpandedId] = useState<string | null>(null);

  const tasksQuery = useQuery({
    queryKey: queryKeys.campaigns.launchTasks(ws, campaign.id),
    queryFn: () => listLaunchTasks(ws, campaign.id),
  });

  // 流量源账号列表需要 campaigns:manage（后端 requirePermission(MANAGE)）；只读成员不请求，避免 403。
  const accountsQuery = useQuery({
    queryKey: queryKeys.trafficSourceAccounts(ws),
    queryFn: () => listTrafficSourceAccounts(ws),
    enabled: canManage,
  });

  const canCreateBase = canManage && campaign.status === 'DRAFT';
  const activeAccounts = (accountsQuery.data ?? []).filter(
    (account) => account.status === 'ACTIVE' && account.trafficSource === 'GOOGLE_ADS',
  );

  const create = async () => {
    if (accountId === '') {
      setCreateError('请选择 Traffic Source Account');
      return;
    }
    setCreating(true);
    setCreateError(null);
    try {
      await createLaunchTask(ws, campaign.id, {
        action: 'CREATE_CAMPAIGN',
        trafficSourceAccountId: accountId,
      });
      await queryClient.invalidateQueries({
        queryKey: queryKeys.campaigns.launchTasks(ws, campaign.id),
      });
      toast.success('任务已排队，等待执行服务领取。');
    } catch (error) {
      if (isApiError(error) && error.code === 'DATA_CONFLICT') {
        setCreateError('相同内容的任务已在执行或排队中，请勿重复提交');
      } else if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
        setCreateError(`${error.message}（已刷新详情）`);
      } else {
        setCreateError(isApiError(error) ? error.message : '创建 Launch Task 失败，请稍后重试');
      }
    } finally {
      setCreating(false);
    }
  };

  const renderCreateArea = () => {
    if (!canManage) {
      return (
        <p className="text-sm text-muted-foreground">
          只读：你没有修改权限，不能创建 Launch Task。
        </p>
      );
    }
    if (!canCreateBase) {
      return (
        <p className="text-sm text-muted-foreground">
          仅草稿状态的 Campaign 可创建 Launch Task（当前状态：{statusLabel(campaign.status)}
          ）。任务成功后 Campaign 会自动启用。
        </p>
      );
    }
    if (accountsQuery.isPending) {
      return <LoadingState label="正在加载流量源账号…" />;
    }
    if (accountsQuery.isError) {
      return (
        <ErrorState
          message={
            isApiError(accountsQuery.error) ? accountsQuery.error.message : '加载流量源账号失败'
          }
          onRetry={() => {
            void accountsQuery.refetch();
          }}
        />
      );
    }
    if (activeAccounts.length === 0) {
      return (
        <p className="text-sm text-muted-foreground">
          没有可用的 Google Ads 流量源账号。请先到{' '}
          <Link
            to={`/w/${ws}/settings/integrations#traffic-source-accounts`}
            className="text-primary underline-offset-4 hover:underline"
          >
            设置 → 流量源账号
          </Link>{' '}
          创建。
        </p>
      );
    }
    return (
      <div className="space-y-3">
        <div className="flex flex-wrap items-end gap-3">
          <div className="space-y-1.5">
            <Label htmlFor="launch-account">Traffic Source Account</Label>
            <Select
              id="launch-account"
              className="w-80"
              value={accountId}
              onChange={(event) => setAccountId(event.target.value)}
            >
              <option value="">请选择启用中的 Google Ads 账号</option>
              {activeAccounts.map((account) => (
                <option key={account.id} value={account.id}>
                  {account.name}（{account.externalAccountId}）
                </option>
              ))}
            </Select>
          </div>
          <Button loading={creating} onClick={() => void create()}>
            创建 Launch Task
          </Button>
        </div>
        <p className="text-xs text-muted-foreground">
          将按当前 Campaign、Offer 与 Ad Groups
          生成待执行内容与校验摘要（提交前不提供预览）；相同内容的任务已经在执行或排队时会被拒绝；审批功能未启用。
        </p>
        <FieldError id="createError-error" message={createError ?? undefined} />
      </div>
    );
  };

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">创建 Launch Task</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>{renderCreateArea()}</CardContent>
      </Card>

      {tasksQuery.isPending ? (
        <LoadingState label="正在加载 Launch Tasks…" />
      ) : tasksQuery.isError ? (
        <ErrorState
          message={
            isApiError(tasksQuery.error) ? tasksQuery.error.message : '加载 Launch Tasks 失败'
          }
          onRetry={() => {
            void tasksQuery.refetch();
          }}
        />
      ) : (
        <>
          <div className="flex items-center justify-between">
            <span className="text-xs text-muted-foreground">
              Launch Tasks（最多显示最近 100 条；状态由后台执行服务更新，可点刷新查看最新）
            </span>
            <Button
              size="sm"
              variant="outline"
              onClick={() => {
                void tasksQuery.refetch();
              }}
            >
              刷新
            </Button>
          </div>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>状态</TableHead>
                  <TableHead>动作</TableHead>
                  <TableHead>Traffic Source Account</TableHead>
                  <TableHead>Attempt</TableHead>
                  <TableHead>Lease Until</TableHead>
                  <TableHead>错误</TableHead>
                  <TableHead>创建 / 完成</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {tasksQuery.data && tasksQuery.data.length > 0 ? (
                  tasksQuery.data.flatMap((task) => {
                    const rows = [
                      <TableRow key={task.id}>
                        <TableCell>
                          <CampaignStatusBadge status={task.status} />
                        </TableCell>
                        <TableCell>{task.action}</TableCell>
                        <TableCell className="font-mono text-xs">
                          {task.trafficSourceAccountId}
                        </TableCell>
                        <TableCell>{task.attempt}</TableCell>
                        <TableCell className="whitespace-nowrap">
                          {formatDateTime(task.leaseUntil)}
                        </TableCell>
                        <TableCell>
                          {task.errorCode || task.errorCategory || task.errorSummary ? (
                            <span className="text-xs text-destructive">
                              {[task.errorCategory, task.errorCode, task.errorSummary]
                                .filter(
                                  (part) => part !== null && part !== undefined && part !== '',
                                )
                                .join(' / ')}
                            </span>
                          ) : (
                            '—'
                          )}
                        </TableCell>
                        <TableCell className="whitespace-nowrap text-xs">
                          {formatDateTime(task.createdAt)}
                          <br />
                          {task.finishedAt ? formatDateTime(task.finishedAt) : '—'}
                        </TableCell>
                        <TableCell>
                          <Button
                            size="sm"
                            variant="outline"
                            onClick={() => setExpandedId(expandedId === task.id ? null : task.id)}
                          >
                            {expandedId === task.id ? '收起详情' : '查看详情'}
                          </Button>
                        </TableCell>
                      </TableRow>,
                    ];
                    if (expandedId === task.id) {
                      rows.push(<LaunchTaskDetail key={`${task.id}-detail`} task={task} />);
                    }
                    return rows;
                  })
                ) : (
                  <TableEmpty colSpan={8}>
                    <EmptyState
                      title="还没有 Launch Task"
                      description="草稿状态的 Campaign 可创建任务；任务成功后 Campaign 与 Ad Group 会自动启用。"
                    />
                  </TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
        </>
      )}
    </div>
  );
}
