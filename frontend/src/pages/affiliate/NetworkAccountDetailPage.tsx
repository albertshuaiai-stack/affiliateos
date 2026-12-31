import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  deleteNetworkAccountCredentials,
  getNetworkAccount,
  putNetworkAccountCredentials,
  updateNetworkAccount,
  type NetworkAccount,
} from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { buildCredentialsPayload, type CredentialRow } from '@/features/affiliate/credentials';
import {
  ACCOUNT_STATUS_TRANSITIONS,
  credentialStatusLabel,
  statusOptions,
  syncStatusLabel,
} from '@/features/affiliate/options';
import {
  networkAccountUpdateSchema,
  type NetworkAccountUpdateValues,
} from '@/features/affiliate/schemas';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';

function AccountEditForm({
  workspaceId,
  account,
}: {
  workspaceId: string;
  account: NetworkAccount;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<NetworkAccountUpdateValues>({
    resolver: zodResolver(networkAccountUpdateSchema),
    defaultValues: {
      label: account.label,
      externalAccountId: account.externalAccountId ?? '',
      status: account.status as NetworkAccountUpdateValues['status'],
    },
  });
  const options = statusOptions(ACCOUNT_STATUS_TRANSITIONS, account.status);

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      const saved = await updateNetworkAccount(workspaceId, account.id, {
        label: values.label,
        // 空串可清空外部账号 ID（后端 trim 后归一为 null）
        externalAccountId: values.externalAccountId.trim(),
        status: values.status,
      });
      reset({
        label: saved.label,
        externalAccountId: saved.externalAccountId ?? '',
        status: saved.status as NetworkAccountUpdateValues['status'],
      });
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      toast.success('已保存。');
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : '保存失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">编辑账号</h2>
        </CardTitle>
      </CardHeader>
      <CardContent>
        <form
          onSubmit={(event) => {
            void onSubmit(event);
          }}
          className="grid gap-4 sm:grid-cols-3"
          noValidate
        >
          <div className="space-y-1.5">
            <Label htmlFor="edit-account-label">账号名称</Label>
            <Input
              id="edit-account-label"
              maxLength={120}
              aria-invalid={errors.label ? true : undefined}
              aria-describedby={errors.label ? 'edit-account-label-error' : undefined}
              {...register('label')}
            />
            {errors.label ? (
              <p id="edit-account-label-error" role="alert" className="text-xs text-destructive">
                {errors.label.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="edit-account-external">外部账号 ID</Label>
            <Input
              id="edit-account-external"
              maxLength={255}
              aria-invalid={errors.externalAccountId ? true : undefined}
              aria-describedby={
                errors.externalAccountId ? 'edit-account-external-error' : undefined
              }
              {...register('externalAccountId')}
            />
            {errors.externalAccountId ? (
              <p id="edit-account-external-error" role="alert" className="text-xs text-destructive">
                {errors.externalAccountId.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="edit-account-status">状态</Label>
            <Select
              id="edit-account-status"
              aria-describedby={errors.status ? 'edit-account-status-error' : undefined}
              {...register('status')}
            >
              {options.map((option) => (
                <option key={option} value={option}>
                  {statusLabel(option)}
                </option>
              ))}
            </Select>
            {errors.status ? (
              <p id="edit-account-status-error" role="alert" className="text-xs text-destructive">
                {errors.status.message}
              </p>
            ) : null}
          </div>
          {submitError ? (
            <p
              role="alert"
              className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive sm:col-span-3"
            >
              {submitError}
            </p>
          ) : null}
          <div className="sm:col-span-3">
            <Button type="submit" loading={submitting}>
              保存
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}

function CredentialsPanel({
  workspaceId,
  account,
}: {
  workspaceId: string;
  account: NetworkAccount;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [rows, setRows] = useState<CredentialRow[]>([{ key: '', value: '' }]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  // 切换账号时清空输入（凭证写-only：输入值不跨账号残留）
  useEffect(() => {
    setRows([{ key: '', value: '' }]);
    setError(null);
    setDeleteError(null);
    setConfirmOpen(false);
  }, [account.id]);

  function updateRow(index: number, field: keyof CredentialRow, value: string): void {
    setRows((previous) =>
      previous.map((row, rowIndex) => (rowIndex === index ? { ...row, [field]: value } : row)),
    );
  }

  async function handleSave(): Promise<void> {
    setError(null);
    const built = buildCredentialsPayload(rows);
    if (!built.ok) {
      setError(built.error);
      return;
    }
    setSaving(true);
    try {
      const result = await putNetworkAccountCredentials(workspaceId, account.id, built.payload);
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      // 提交后立即清空输入（永不回显/不保留在内存里）
      setRows([{ key: '', value: '' }]);
      toast.success(
        `凭证已保存（版本 v${result.credentialVersion}，状态 ${credentialStatusLabel(result.credentialStatus)}）；输入已清空，不回显。`,
      );
    } catch (saveError) {
      setError(isApiError(saveError) ? saveError.message : '保存凭证失败，请稍后重试');
    } finally {
      setSaving(false);
    }
  }

  async function handleDelete(): Promise<void> {
    setDeleting(true);
    setDeleteError(null);
    try {
      await deleteNetworkAccountCredentials(workspaceId, account.id);
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      setConfirmOpen(false);
      toast.success('凭证已删除（状态：未配置）。');
    } catch (deleteFailure) {
      setDeleteError(
        isApiError(deleteFailure) ? deleteFailure.message : '删除凭证失败，请稍后重试',
      );
    } finally {
      setDeleting(false);
    }
  }

  const configured = account.credentialStatus === 'CONFIGURED';

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">凭证（仅所有者可见/可写）</h2>
        </CardTitle>
        <p className="text-sm text-muted-foreground">
          当前状态：
          <StatusBadge status={account.credentialStatus} />{' '}
          <span className="ml-1">{credentialStatusLabel(account.credentialStatus)}</span>
          <span className="ml-2 text-xs">仅显示状态，不展示任何明文/密文；凭证值只写不回显。</span>
        </p>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="space-y-2">
          {rows.map((row, index) => (
            <div key={index} className="flex flex-wrap items-end gap-2">
              <div className="w-48 space-y-1">
                <Label className="sr-only" htmlFor={`credential-key-${index}`}>
                  凭证字段名 {index + 1}
                </Label>
                <Input
                  id={`credential-key-${index}`}
                  placeholder="字段名（如 apiKey）"
                  autoComplete="off"
                  maxLength={64}
                  value={row.key}
                  onChange={(event) => updateRow(index, 'key', event.target.value)}
                />
              </div>
              <div className="min-w-56 flex-1 space-y-1">
                <Label className="sr-only" htmlFor={`credential-value-${index}`}>
                  凭证值 {index + 1}
                </Label>
                <Input
                  id={`credential-value-${index}`}
                  type="password"
                  placeholder="凭证值（只写不回显）"
                  autoComplete="off"
                  maxLength={4096}
                  value={row.value}
                  onChange={(event) => updateRow(index, 'value', event.target.value)}
                />
              </div>
              <Button
                type="button"
                variant="ghost"
                size="sm"
                aria-label={`删除字段 ${index + 1}`}
                onClick={() =>
                  setRows((previous) =>
                    previous.length > 1
                      ? previous.filter((_, rowIndex) => rowIndex !== index)
                      : [{ key: '', value: '' }],
                  )
                }
              >
                移除
              </Button>
            </div>
          ))}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => setRows((previous) => [...previous, { key: '', value: '' }])}
          >
            添加字段
          </Button>
          <Button
            type="button"
            loading={saving}
            onClick={() => {
              void handleSave();
            }}
          >
            保存凭证
          </Button>
          {configured ? (
            <Button
              type="button"
              variant="destructive"
              onClick={() => {
                setDeleteError(null);
                setConfirmOpen(true);
              }}
            >
              删除凭证
            </Button>
          ) : null}
        </div>
        {error ? (
          <p
            role="alert"
            className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            {error}
          </p>
        ) : null}
      </CardContent>
      <ConfirmDialog
        open={confirmOpen}
        title="删除凭证？"
        description="删除后该平台账号的凭证状态变为「未配置」；依赖该凭证的查询/同步可能失败。此操作不可恢复（凭证仅保留当前版本，无历史）。"
        confirmLabel="删除凭证"
        pending={deleting}
        error={deleteError}
        onConfirm={() => {
          void handleDelete();
        }}
        onCancel={() => {
          if (!deleting) {
            setConfirmOpen(false);
            setDeleteError(null);
          }
        }}
      />
    </Card>
  );
}

/** 平台账号详情（4.3）：基本信息 + 编辑（affiliate:manage）+ 凭证（仅 affiliate:credentials_manage / OWNER）。 */
export function NetworkAccountDetailPage() {
  const { ws = '', accountId = '' } = useParams<{ ws: string; accountId: string }>();
  const canManage = useCan('affiliate:manage');
  const canCredentials = useCan('affiliate:credentials_manage');
  const query = useQuery({
    queryKey: queryKeys.affiliate.networkAccount(ws, accountId),
    queryFn: () => getNetworkAccount(ws, accountId),
  });

  if (query.isPending) return <PageSkeleton label="正在加载平台账号…" />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title="平台账号不存在或已无权访问"
          description="该账号可能不存在、已删除，或你没有访问权限。"
          backTo={`/w/${ws}/affiliate/accounts`}
          backLabel="返回平台账号"
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载平台账号失败'}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const account = query.data;

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/affiliate/accounts`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        ← 返回平台账号
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">{account.label}</h1>
        <StatusBadge status={account.status} />
        <span className="font-mono text-xs text-muted-foreground">{account.networkCode}</span>
        <Link
          to={`/w/${ws}/affiliate/programs?networkAccountId=${account.id}`}
          className="text-sm text-primary underline-offset-4 hover:underline"
        >
          查看该账号的 Programs
        </Link>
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
              <dt className="text-xs text-muted-foreground">平台代码</dt>
              <dd className="font-mono text-xs">{account.networkCode}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">外部账号 ID</dt>
              <dd className="font-mono text-xs">{account.externalAccountId ?? '—'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">状态</dt>
              <dd>
                <StatusBadge status={account.status} />
              </dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">同步状态</dt>
              <dd>{syncStatusLabel(account.syncStatus)}</dd>
            </div>
            {canCredentials ? (
              <div>
                <dt className="text-xs text-muted-foreground">凭证</dt>
                <dd>{credentialStatusLabel(account.credentialStatus)}</dd>
              </div>
            ) : null}
            <div>
              <dt className="text-xs text-muted-foreground">创建时间</dt>
              <dd className="text-xs">{formatDateTime(account.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">更新时间</dt>
              <dd className="text-xs">{formatDateTime(account.updatedAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">账号 ID</dt>
              <dd className="font-mono text-xs">{account.id}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage ? (
        <AccountEditForm workspaceId={ws} account={account} />
      ) : (
        <p className="text-sm text-muted-foreground">只读：你没有修改权限，不能编辑该账号。</p>
      )}

      {canCredentials ? <CredentialsPanel workspaceId={ws} account={account} /> : null}
    </div>
  );
}
