import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createTrafficSourceAccount,
  listTrafficSourceAccounts,
  listTrafficSources,
  revokeTrafficSourceAccount,
  rotateTrafficSourceAccountToken,
  type TrafficSourceAccount,
} from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { Input } from '@/components/ui/input';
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
import { TRAFFIC_SOURCE_CODES } from '@/features/campaigns/options';
import {
  buildTrafficSourceAccountBody,
  trafficSourceAccountDefaults,
  trafficSourceAccountSchema,
  type TrafficSourceAccountValues,
} from '@/features/campaigns/schemas';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';

type PendingAction = { kind: 'rotate' | 'revoke'; account: TrafficSourceAccount } | null;

/**
 * 流量源账号（4.4 traffic-source-accounts；与 4.3 network-accounts 是两个资源）。
 * 列表/创建/轮换/吊销需 campaigns:manage；token 仅在创建/轮换响应中出现一次（弹窗 + 复制 + 「我已保存」关闭），
 * 不写 localStorage / 不写日志 / 列表不返回 token/hash。adsPushEnabled 只读展示（G10：无修改 API）。
 */
export function TrafficSourceAccountsPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [revealed, setRevealed] = useState<{
    title: string;
    accountName: string;
    token: string;
  } | null>(null);
  const [copied, setCopied] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const [pendingAction, setPendingAction] = useState<PendingAction>(null);
  const [creating, setCreating] = useState(false);

  const listQuery = useQuery({
    queryKey: queryKeys.trafficSourceAccounts(ws),
    queryFn: () => listTrafficSourceAccounts(ws),
    enabled: ws.length > 0,
  });
  const sourcesQuery = useQuery({
    queryKey: queryKeys.trafficSources(ws),
    queryFn: () => listTrafficSources(ws),
    enabled: ws.length > 0,
    staleTime: 5 * 60_000,
  });
  const activeSources = (sourcesQuery.data ?? []).filter((source) => source.status === 'ACTIVE');
  const sourceOptions =
    activeSources.length > 0
      ? activeSources.map((source) => source.code)
      : [...TRAFFIC_SOURCE_CODES];

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<TrafficSourceAccountValues>({
    resolver: zodResolver(trafficSourceAccountSchema),
    defaultValues: trafficSourceAccountDefaults,
  });

  const copyToken = async (token: string) => {
    try {
      if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(token);
        setCopied(true);
        window.setTimeout(() => setCopied(false), 2000);
      }
    } catch {
      setCopied(false);
    }
  };

  const onSubmit = handleSubmit(async (values) => {
    setCreating(true);
    setCreateError(null);
    try {
      const created = await createTrafficSourceAccount(ws, buildTrafficSourceAccountBody(values));
      await queryClient.invalidateQueries({ queryKey: queryKeys.trafficSourceAccounts(ws) });
      reset(trafficSourceAccountDefaults);
      if (created.token) {
        setCopied(false);
        setRevealed({
          title: '账号已创建：token 仅显示一次',
          accountName: created.name,
          token: created.token,
        });
      }
      toast.success('已创建流量源账号。');
    } catch (error) {
      if (isApiError(error) && error.code === 'DATA_CONFLICT') {
        setCreateError('该流量源 + 外部账号 ID 已存在，请核对后重试');
      } else {
        setCreateError(isApiError(error) ? error.message : '创建流量源账号失败，请稍后重试');
      }
    } finally {
      setCreating(false);
    }
  });

  const runPending = async () => {
    const action = pendingAction;
    if (!action) return;
    setPending(true);
    setActionError(null);
    try {
      if (action.kind === 'rotate') {
        const rotated = await rotateTrafficSourceAccountToken(ws, action.account.id);
        if (rotated.token) {
          setCopied(false);
          setRevealed({
            title: 'token 已轮换：新 token 仅显示一次',
            accountName: rotated.name,
            token: rotated.token,
          });
        }
        toast.success('已轮换 token（旧 token 立即失效）。');
      } else {
        await revokeTrafficSourceAccount(ws, action.account.id);
        toast.success('已吊销流量源账号。');
      }
      await queryClient.invalidateQueries({ queryKey: queryKeys.trafficSourceAccounts(ws) });
      setPendingAction(null);
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({ queryKey: queryKeys.trafficSourceAccounts(ws) });
        setActionError(`${error.message}（已刷新列表）`);
      } else {
        setActionError(isApiError(error) ? error.message : '操作失败，请稍后重试');
      }
    } finally {
      setPending(false);
    }
  };

  const dialogMeta =
    pendingAction?.kind === 'rotate'
      ? {
          title: '轮换 token？',
          description: `${pendingAction.account.name}（${pendingAction.account.externalAccountId}）\n旧 token 立即失效；新 token 仅显示一次（弹窗 + 复制），关闭后不可再查看。`,
          confirmLabel: '轮换 token',
        }
      : pendingAction?.kind === 'revoke'
        ? {
            title: '吊销流量源账号？',
            description: `${pendingAction.account.name}（${pendingAction.account.externalAccountId}）\n吊销后该账号的 token 会被清空，不可再轮换，也不能用于 Launch Task；依赖它的回传认证与数据推送将失败；不可恢复。`,
            confirmLabel: '吊销',
          }
        : null;

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/settings`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        ← 返回设置
      </Link>
      <div>
        <h1 className="text-xl font-semibold">流量源账号</h1>
        <p className="text-sm text-muted-foreground">
          流量源账号是广告平台账号（用于 Launch Task 与数据推送）。列表 / 创建 / 轮换 /
          吊销需要管理权限；
          token（访问令牌）仅在创建或轮换时显示一次，关闭后不可再查看，也不会写入浏览器存储；「广告推送开关」目前只读。
        </p>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">新建流量源账号</h2>
          </CardTitle>
          <p className="text-sm text-muted-foreground">
            默认流量源为 Google Ads（仅启用中的可选）；Google Ads 客户 ID 去掉横杠后需为 4–33
            位数字（其他流量源为 4–64 位字母 / 数字 / _ / -）； 币种为 3 位 ISO 代码；时区为 IANA
            名称（如 Asia/Shanghai）；同一流量源下外部账号 ID 不能重复。
          </p>
        </CardHeader>
        <CardContent>
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="grid gap-3 sm:grid-cols-3"
            noValidate
          >
            <div className="space-y-1">
              <Label htmlFor="tsa-source">流量源</Label>
              <Select id="tsa-source" {...register('trafficSourceCode')}>
                {sourceOptions.map((code) => (
                  <option key={code} value={code}>
                    {code}
                  </option>
                ))}
              </Select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-external">外部账号 ID</Label>
              <Input
                id="tsa-external"
                placeholder="Google Ads：123-456-7890 或 1234567890"
                aria-invalid={errors.externalAccountId ? true : undefined}
                {...register('externalAccountId')}
              />
              <FieldError message={errors.externalAccountId?.message} />
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-name">账号名称</Label>
              <Input
                id="tsa-name"
                maxLength={120}
                aria-invalid={errors.name ? true : undefined}
                {...register('name')}
              />
              <FieldError message={errors.name?.message} />
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-currency">币种（ISO-4217）</Label>
              <Input
                id="tsa-currency"
                maxLength={3}
                placeholder="USD"
                aria-invalid={errors.currency ? true : undefined}
                {...register('currency')}
              />
              <FieldError message={errors.currency?.message} />
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-timezone">时区（IANA）</Label>
              <Input
                id="tsa-timezone"
                placeholder="UTC / Asia/Shanghai / America/New_York"
                aria-invalid={errors.timezone ? true : undefined}
                {...register('timezone')}
              />
              <FieldError message={errors.timezone?.message} />
            </div>
            <div className="flex items-end">
              <Button type="submit" loading={creating}>
                创建账号
              </Button>
            </div>
            <div className="sm:col-span-3">
              <FieldError message={createError ?? undefined} />
            </div>
          </form>
        </CardContent>
      </Card>

      {actionError ? (
        <p role="alert" className="text-sm text-destructive">
          {actionError}
        </p>
      ) : null}

      {listQuery.isPending ? (
        <LoadingState label="正在加载流量源账号…" />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载流量源账号失败'}
          onRetry={() => {
            void listQuery.refetch();
          }}
        />
      ) : (
        <TableWrapper>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>名称</TableHead>
                <TableHead>流量源</TableHead>
                <TableHead>外部账号 ID</TableHead>
                <TableHead>币种</TableHead>
                <TableHead>时区</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>adsPushEnabled</TableHead>
                <TableHead>tokenVersion</TableHead>
                <TableHead>最近推送</TableHead>
                <TableHead>操作</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {listQuery.data && listQuery.data.length > 0 ? (
                listQuery.data.map((account) => {
                  const revoked = account.status === 'REVOKED';
                  return (
                    <TableRow key={account.id}>
                      <TableCell className="font-medium">{account.name}</TableCell>
                      <TableCell>{account.trafficSource}</TableCell>
                      <TableCell className="font-mono text-xs">
                        {account.externalAccountId}
                      </TableCell>
                      <TableCell>{account.currency}</TableCell>
                      <TableCell>{account.timezone}</TableCell>
                      <TableCell>
                        <CampaignStatusBadge status={account.status} />
                      </TableCell>
                      <TableCell>{account.adsPushEnabled ? 'true（只读）' : 'false'}</TableCell>
                      <TableCell>{account.tokenVersion}</TableCell>
                      <TableCell className="whitespace-nowrap">
                        {formatDateTime(account.lastPushAt)}
                      </TableCell>
                      <TableCell>
                        <div className="flex flex-wrap items-center gap-2">
                          <Button
                            size="sm"
                            variant="outline"
                            disabled={revoked}
                            title={revoked ? '已吊销账号不能轮换 token' : undefined}
                            onClick={() => {
                              setActionError(null);
                              setPendingAction({ kind: 'rotate', account });
                            }}
                          >
                            轮换 token
                          </Button>
                          <Button
                            size="sm"
                            variant="outline"
                            disabled={revoked}
                            onClick={() => {
                              setActionError(null);
                              setPendingAction({ kind: 'revoke', account });
                            }}
                          >
                            吊销
                          </Button>
                          {revoked ? (
                            <span className="text-xs text-muted-foreground">已吊销（幂等）</span>
                          ) : null}
                        </div>
                      </TableCell>
                    </TableRow>
                  );
                })
              ) : (
                <TableEmpty colSpan={10}>
                  <EmptyState
                    title="还没有流量源账号"
                    description="创建后会返回一次性 token；Launch Task 需要启用中的 Google Ads 账号。"
                    action={
                      <Button
                        size="sm"
                        onClick={() => document.getElementById('tsa-external')?.focus()}
                      >
                        新建流量源账号
                      </Button>
                    }
                  />
                </TableEmpty>
              )}
            </TableBody>
          </Table>
        </TableWrapper>
      )}

      <ConfirmDialog
        open={pendingAction !== null && dialogMeta !== null}
        title={dialogMeta?.title ?? ''}
        description={dialogMeta?.description}
        confirmLabel={dialogMeta?.confirmLabel}
        danger={pendingAction?.kind === 'revoke'}
        pending={pending}
        error={actionError}
        onCancel={() => {
          if (pending) return;
          setPendingAction(null);
          setActionError(null);
        }}
        onConfirm={() => {
          void runPending();
        }}
      />

      {revealed ? (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="tsa-token-title"
            className="w-full max-w-lg rounded-lg border bg-card p-6 shadow-lg"
          >
            <h2 id="tsa-token-title" className="text-base font-semibold">
              {revealed.title}
            </h2>
            <p className="mt-1 text-sm text-muted-foreground">
              {revealed.accountName}：token
              仅显示一次（不会写入浏览器存储或日志；关闭后不可再查看）。
            </p>
            <div className="mt-3 flex items-center gap-2">
              <code className="flex-1 rounded border bg-muted px-2 py-1 font-mono text-xs break-all select-all">
                {revealed.token}
              </code>
              <Button size="sm" variant="outline" onClick={() => void copyToken(revealed.token)}>
                {copied ? '已复制' : '复制'}
              </Button>
            </div>
            <p className="mt-3 text-xs text-muted-foreground">
              该 token 用于投放执行服务拉取 Launch Task 数据，请妥善保存。
            </p>
            <div className="mt-4 flex justify-end">
              <Button
                onClick={() => {
                  setRevealed(null);
                  setCopied(false);
                }}
              >
                我已保存（关闭）
              </Button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
}
