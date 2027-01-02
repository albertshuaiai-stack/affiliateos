import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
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
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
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
  const { t } = useI18n();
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
              <span>{task.approvalId ?? t('campaign.launch.notEnabled')}</span>
              <span> / </span>
              <span>{task.decisionId ?? t('campaign.launch.notEnabled')}</span>
            </div>
          </div>
          <div>
            <div className="text-muted-foreground">trafficSourceAccountId</div>
            <div className="font-mono break-all">{task.trafficSourceAccountId}</div>
          </div>
          <div>
            <div className="text-muted-foreground">{t('campaign.launch.timeLabel')}</div>
            <div>
              {textOrDash(task.startedAt)} / {textOrDash(task.finishedAt)} /{' '}
              {textOrDash(task.leaseUntil)} / {formatDateTime(task.updatedAt)}
            </div>
          </div>
          <div className="sm:col-span-2">
            <div className="text-muted-foreground">{t('campaign.launch.errorLabel')}</div>
            <div>
              {textOrDash(task.errorCategory)} / {textOrDash(task.errorCode)} /{' '}
              {textOrDash(task.errorSummary)}
            </div>
          </div>
          <div className="sm:col-span-2">
            <details className="rounded border bg-muted/30 p-2">
              <summary className="cursor-pointer text-xs text-muted-foreground">
                {t('campaign.launch.techInfo')}
              </summary>
              <div className="mt-2 text-muted-foreground">
                {t('campaign.launch.payloadReadonly')}
              </div>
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
  const { t, locale } = useI18n();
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
      setCreateError(t('campaign.launch.errAccountRequired'));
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
      toast.success(t('campaign.launch.queued'));
    } catch (error) {
      if (isApiError(error) && error.code === 'DATA_CONFLICT') {
        setCreateError(t('campaign.launch.duplicate'));
      } else if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
        setCreateError(t('campaign.launch.refreshedError', { message: error.message }));
      } else {
        setCreateError(isApiError(error) ? error.message : t('campaign.launch.createFailed'));
      }
    } finally {
      setCreating(false);
    }
  };

  const renderCreateArea = () => {
    if (!canManage) {
      return <p className="text-sm text-muted-foreground">{t('campaign.launch.readOnly')}</p>;
    }
    if (!canCreateBase) {
      return (
        <p className="text-sm text-muted-foreground">
          {t('campaign.launch.onlyDraftPrefix')}
          {statusLabel(campaign.status, locale)}
          {t('campaign.launch.onlyDraftSuffix')}
        </p>
      );
    }
    if (accountsQuery.isPending) {
      return <PageSkeleton label={t('campaign.launch.loadingAccounts')} />;
    }
    if (accountsQuery.isError) {
      return (
        <ErrorState
          message={
            isApiError(accountsQuery.error)
              ? accountsQuery.error.message
              : t('campaign.launch.accountsLoadFailed')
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
          {t('campaign.launch.noAccountsPrefix')}{' '}
          <Link
            to={`/w/${ws}/settings/integrations#traffic-source-accounts`}
            className="text-primary underline-offset-4 hover:underline"
          >
            {t('campaign.launch.noAccountsLink')}
          </Link>{' '}
          {t('campaign.launch.noAccountsSuffix')}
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
              <option value="">{t('campaign.launch.accountPlaceholder')}</option>
              {activeAccounts.map((account) => (
                <option key={account.id} value={account.id}>
                  {account.name}（{account.externalAccountId}）
                </option>
              ))}
            </Select>
          </div>
          <Button loading={creating} onClick={() => void create()}>
            {t('campaign.launch.createTitle')}
          </Button>
        </div>
        <p className="text-xs text-muted-foreground">{t('campaign.launch.createDesc')}</p>
        <FieldError id="createError-error" message={createError ?? undefined} />
      </div>
    );
  };

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('campaign.launch.createTitle')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>{renderCreateArea()}</CardContent>
      </Card>

      {tasksQuery.isPending ? (
        <PageSkeleton label={t('campaign.launch.loading')} />
      ) : tasksQuery.isError ? (
        <ErrorState
          message={
            isApiError(tasksQuery.error)
              ? tasksQuery.error.message
              : t('campaign.launch.loadFailed')
          }
          onRetry={() => {
            void tasksQuery.refetch();
          }}
        />
      ) : (
        <>
          <div className="flex items-center justify-between">
            <span className="text-xs text-muted-foreground">{t('campaign.launch.listNote')}</span>
            <Button
              size="sm"
              variant="outline"
              onClick={() => {
                void tasksQuery.refetch();
              }}
            >
              {t('campaign.launch.refresh')}
            </Button>
          </div>
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('campaign.common.status')}</TableHead>
                  <TableHead>{t('campaign.launch.col.action')}</TableHead>
                  <TableHead>Traffic Source Account</TableHead>
                  <TableHead>Attempt</TableHead>
                  <TableHead>Lease Until</TableHead>
                  <TableHead>{t('campaign.launch.col.error')}</TableHead>
                  <TableHead>{t('campaign.launch.col.createdFinished')}</TableHead>
                  <TableHead>{t('campaign.common.actions')}</TableHead>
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
                            {expandedId === task.id
                              ? t('campaign.launch.collapse')
                              : t('campaign.common.viewDetail')}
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
                      title={t('campaign.launch.emptyTitle')}
                      description={t('campaign.launch.emptyDesc')}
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
