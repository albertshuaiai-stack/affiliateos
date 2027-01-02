import { useEffect, useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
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
  const { t } = useI18n();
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
    resolver: localizedZodResolver(networkAccountUpdateSchema),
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
      toast.success(t('affiliate.offer.saved'));
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : t('affiliate.common.saveFailed'));
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('affiliate.accountDetail.editTitle')}</h2>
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
            <Label htmlFor="edit-account-label">{t('affiliate.common.accountName')}</Label>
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
            <Label htmlFor="edit-account-external">{t('affiliate.common.externalAccountId')}</Label>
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
            <Label htmlFor="edit-account-status">{t('affiliate.common.status')}</Label>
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
              {t('affiliate.common.save')}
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
  const { t } = useI18n();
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
        t('affiliate.accountDetail.credentialSaved', {
          version: result.credentialVersion,
          status: credentialStatusLabel(result.credentialStatus),
        }),
      );
    } catch (saveError) {
      setError(
        isApiError(saveError)
          ? saveError.message
          : t('affiliate.accountDetail.credentialSaveFailed'),
      );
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
      toast.success(t('affiliate.accountDetail.credentialDeleted'));
    } catch (deleteFailure) {
      setDeleteError(
        isApiError(deleteFailure)
          ? deleteFailure.message
          : t('affiliate.accountDetail.credentialDeleteFailed'),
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
          <h2 className="text-base font-semibold">
            {t('affiliate.accountDetail.credentialTitle')}
          </h2>
        </CardTitle>
        <p className="text-sm text-muted-foreground">
          {t('affiliate.accountDetail.currentStatus')}
          <StatusBadge status={account.credentialStatus} />{' '}
          <span className="ml-1">{credentialStatusLabel(account.credentialStatus)}</span>
          <span className="ml-2 text-xs">{t('affiliate.accountDetail.credentialNote')}</span>
        </p>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="space-y-2">
          {rows.map((row, index) => (
            <div key={index} className="flex flex-wrap items-end gap-2">
              <div className="w-48 space-y-1">
                <Label className="sr-only" htmlFor={`credential-key-${index}`}>
                  {t('affiliate.accountDetail.fieldName', { n: index + 1 })}
                </Label>
                <Input
                  id={`credential-key-${index}`}
                  placeholder={t('affiliate.accountDetail.fieldNamePlaceholder')}
                  autoComplete="off"
                  maxLength={64}
                  value={row.key}
                  onChange={(event) => updateRow(index, 'key', event.target.value)}
                />
              </div>
              <div className="min-w-56 flex-1 space-y-1">
                <Label className="sr-only" htmlFor={`credential-value-${index}`}>
                  {t('affiliate.accountDetail.fieldValue', { n: index + 1 })}
                </Label>
                <Input
                  id={`credential-value-${index}`}
                  type="password"
                  placeholder={t('affiliate.accountDetail.fieldValuePlaceholder')}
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
                aria-label={t('affiliate.accountDetail.removeFieldAria', { n: index + 1 })}
                onClick={() =>
                  setRows((previous) =>
                    previous.length > 1
                      ? previous.filter((_, rowIndex) => rowIndex !== index)
                      : [{ key: '', value: '' }],
                  )
                }
              >
                {t('affiliate.accountDetail.remove')}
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
            {t('affiliate.accountDetail.addField')}
          </Button>
          <Button
            type="button"
            loading={saving}
            onClick={() => {
              void handleSave();
            }}
          >
            {t('affiliate.accountDetail.saveCredentials')}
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
              {t('affiliate.accountDetail.deleteCredentials')}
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
        title={t('affiliate.accountDetail.deleteConfirmTitle')}
        description={t('affiliate.accountDetail.deleteConfirmDesc')}
        confirmLabel={t('affiliate.accountDetail.deleteCredentials')}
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
  const { t } = useI18n();
  const { ws = '', accountId = '' } = useParams<{ ws: string; accountId: string }>();
  const canManage = useCan('affiliate:manage');
  const canCredentials = useCan('affiliate:credentials_manage');
  const query = useQuery({
    queryKey: queryKeys.affiliate.networkAccount(ws, accountId),
    queryFn: () => getNetworkAccount(ws, accountId),
  });

  if (query.isPending) return <PageSkeleton label={t('affiliate.accounts.loading')} />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title={t('affiliate.accountDetail.notFoundTitle')}
          description={t('affiliate.accountDetail.notFoundDesc')}
          backTo={`/w/${ws}/affiliate/accounts`}
          backLabel={t('affiliate.accountDetail.back')}
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : t('affiliate.accounts.loadFailed')}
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
        {t('affiliate.accountDetail.backArrow')}
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">{account.label}</h1>
        <StatusBadge status={account.status} />
        <span className="font-mono text-xs text-muted-foreground">{account.networkCode}</span>
        <Link
          to={`/w/${ws}/affiliate/programs?networkAccountId=${account.id}`}
          className="text-sm text-primary underline-offset-4 hover:underline"
        >
          {t('affiliate.accountDetail.viewPrograms')}
        </Link>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('affiliate.common.basic')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.accountDetail.field.networkCode')}
              </dt>
              <dd className="font-mono text-xs">{account.networkCode}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.common.externalAccountId')}
              </dt>
              <dd className="font-mono text-xs">{account.externalAccountId ?? '—'}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.common.status')}</dt>
              <dd>
                <StatusBadge status={account.status} />
              </dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.accountDetail.field.syncStatus')}
              </dt>
              <dd>{syncStatusLabel(account.syncStatus)}</dd>
            </div>
            {canCredentials ? (
              <div>
                <dt className="text-xs text-muted-foreground">
                  {t('affiliate.common.credentials')}
                </dt>
                <dd>{credentialStatusLabel(account.credentialStatus)}</dd>
              </div>
            ) : null}
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.common.createdAt')}</dt>
              <dd className="text-xs">{formatDateTime(account.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.common.updatedAt')}</dt>
              <dd className="text-xs">{formatDateTime(account.updatedAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.accountDetail.field.accountId')}
              </dt>
              <dd className="font-mono text-xs">{account.id}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage ? (
        <AccountEditForm workspaceId={ws} account={account} />
      ) : (
        <p className="text-sm text-muted-foreground">{t('affiliate.accountDetail.readOnly')}</p>
      )}

      {canCredentials ? <CredentialsPanel workspaceId={ws} account={account} /> : null}
    </div>
  );
}
