import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { SecretRevealDialog } from '@/components/feedback/SecretRevealDialog';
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
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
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
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';

type PendingAction = { kind: 'rotate' | 'revoke'; account: TrafficSourceAccount } | null;

/**
 * 流量源账号（4.4 traffic-source-accounts；与 4.3 network-accounts 是两个资源）。
 * 列表/创建/轮换/吊销需 campaigns:manage；token 仅在创建/轮换响应中出现一次（弹窗 + 复制 + 「我已保存」关闭），
 * 不写 localStorage / 不写日志 / 列表不返回 token/hash。adsPushEnabled 只读展示（G10：无修改 API）。
 */
export function TrafficSourceAccountsPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [revealed, setRevealed] = useState<{
    titleKey: MessageKey;
    accountName: string;
    token: string;
  } | null>(null);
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
    resolver: localizedZodResolver(trafficSourceAccountSchema),
    defaultValues: trafficSourceAccountDefaults,
  });

  const onSubmit = handleSubmit(async (values) => {
    setCreating(true);
    setCreateError(null);
    try {
      const created = await createTrafficSourceAccount(ws, buildTrafficSourceAccountBody(values));
      await queryClient.invalidateQueries({ queryKey: queryKeys.trafficSourceAccounts(ws) });
      reset(trafficSourceAccountDefaults);
      if (created.token) {
        setRevealed({
          titleKey: 'tsa.reveal.createdTitle',
          accountName: created.name,
          token: created.token,
        });
      }
      toast.success(t('tsa.toast.created'));
    } catch (error) {
      if (isApiError(error) && error.code === 'DATA_CONFLICT') {
        setCreateError(t('tsa.err.duplicate'));
      } else {
        setCreateError(isApiError(error) ? error.message : t('tsa.err.createFailed'));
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
          setRevealed({
            titleKey: 'tsa.reveal.rotatedTitle',
            accountName: rotated.name,
            token: rotated.token,
          });
        }
        toast.success(t('tsa.toast.rotated'));
      } else {
        await revokeTrafficSourceAccount(ws, action.account.id);
        toast.success(t('tsa.toast.revoked'));
      }
      await queryClient.invalidateQueries({ queryKey: queryKeys.trafficSourceAccounts(ws) });
      setPendingAction(null);
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({ queryKey: queryKeys.trafficSourceAccounts(ws) });
        setActionError(t('tsa.err.conflictRefresh', { message: error.message }));
      } else {
        setActionError(isApiError(error) ? error.message : t('tsa.err.actionFailed'));
      }
    } finally {
      setPending(false);
    }
  };

  const dialogMeta =
    pendingAction?.kind === 'rotate'
      ? {
          title: t('tsa.confirm.rotate.title'),
          description: t('tsa.confirm.rotate.desc', {
            name: pendingAction.account.name,
            externalId: pendingAction.account.externalAccountId,
          }),
          confirmLabel: t('tsa.confirm.rotate.confirmLabel'),
        }
      : pendingAction?.kind === 'revoke'
        ? {
            title: t('tsa.confirm.revoke.title'),
            description: t('tsa.confirm.revoke.desc', {
              name: pendingAction.account.name,
              externalId: pendingAction.account.externalAccountId,
            }),
            confirmLabel: t('tsa.confirm.revoke.confirmLabel'),
          }
        : null;

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/settings`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('settings.integrations.back')}
      </Link>
      <div>
        <h1 className="text-xl font-semibold">{t('tsa.title')}</h1>
        <p className="text-sm text-muted-foreground">{t('tsa.desc')}</p>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('tsa.create.title')}</h2>
          </CardTitle>
          <p className="text-sm text-muted-foreground">{t('tsa.create.desc')}</p>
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
              <Label htmlFor="tsa-source">{t('tsa.field.source')}</Label>
              <Select id="tsa-source" {...register('trafficSourceCode')}>
                {sourceOptions.map((code) => (
                  <option key={code} value={code}>
                    {code}
                  </option>
                ))}
              </Select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-external">{t('tsa.field.external')}</Label>
              <Input
                id="tsa-external"
                placeholder={t('tsa.field.externalPlaceholder')}
                aria-invalid={errors.externalAccountId ? true : undefined}
                aria-describedby={errors.externalAccountId ? 'tsa-external-error' : undefined}
                {...register('externalAccountId')}
              />
              <FieldError id="tsa-external-error" message={errors.externalAccountId?.message} />
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-name">{t('tsa.field.name')}</Label>
              <Input
                id="tsa-name"
                maxLength={120}
                aria-invalid={errors.name ? true : undefined}
                aria-describedby={errors.name ? 'tsa-name-error' : undefined}
                {...register('name')}
              />
              <FieldError id="tsa-name-error" message={errors.name?.message} />
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-currency">{t('tsa.field.currency')}</Label>
              <Input
                id="tsa-currency"
                maxLength={3}
                placeholder="USD"
                aria-invalid={errors.currency ? true : undefined}
                aria-describedby={errors.currency ? 'tsa-currency-error' : undefined}
                {...register('currency')}
              />
              <FieldError id="tsa-currency-error" message={errors.currency?.message} />
            </div>
            <div className="space-y-1">
              <Label htmlFor="tsa-timezone">{t('tsa.field.timezone')}</Label>
              <Input
                id="tsa-timezone"
                placeholder="UTC / Asia/Shanghai / America/New_York"
                aria-invalid={errors.timezone ? true : undefined}
                aria-describedby={errors.timezone ? 'tsa-timezone-error' : undefined}
                {...register('timezone')}
              />
              <FieldError id="tsa-timezone-error" message={errors.timezone?.message} />
            </div>
            <div className="flex items-end">
              <Button type="submit" loading={creating}>
                {t('tsa.submit')}
              </Button>
            </div>
            <div className="sm:col-span-3">
              <FieldError id="createError-error" message={createError ?? undefined} />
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
        <PageSkeleton label={t('tsa.loading')} />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : t('tsa.loadFailed')}
          onRetry={() => {
            void listQuery.refetch();
          }}
        />
      ) : (
        <TableWrapper>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{t('tsa.col.name')}</TableHead>
                <TableHead>{t('tsa.col.source')}</TableHead>
                <TableHead>{t('tsa.col.external')}</TableHead>
                <TableHead>{t('tsa.col.currency')}</TableHead>
                <TableHead>{t('tsa.col.timezone')}</TableHead>
                <TableHead>{t('tsa.col.status')}</TableHead>
                <TableHead>adsPushEnabled</TableHead>
                <TableHead>tokenVersion</TableHead>
                <TableHead>{t('tsa.col.lastPush')}</TableHead>
                <TableHead>{t('tsa.col.actions')}</TableHead>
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
                      <TableCell>{account.adsPushEnabled ? t('tsa.push.true') : 'false'}</TableCell>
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
                            title={revoked ? t('tsa.action.rotateDisabled') : undefined}
                            onClick={() => {
                              setActionError(null);
                              setPendingAction({ kind: 'rotate', account });
                            }}
                          >
                            {t('tsa.action.rotate')}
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
                            {t('tsa.action.revoke')}
                          </Button>
                          {revoked ? (
                            <span className="text-xs text-muted-foreground">
                              {t('tsa.action.revoked')}
                            </span>
                          ) : null}
                        </div>
                      </TableCell>
                    </TableRow>
                  );
                })
              ) : (
                <TableEmpty colSpan={10}>
                  <EmptyState
                    title={t('tsa.empty.title')}
                    description={t('tsa.empty.desc')}
                    action={
                      <Button
                        size="sm"
                        onClick={() => document.getElementById('tsa-external')?.focus()}
                      >
                        {t('tsa.empty.action')}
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
        danger
        acknowledge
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
        <SecretRevealDialog
          title={t(revealed.titleKey)}
          description={t('tsa.reveal.desc', { accountName: revealed.accountName })}
          secret={revealed.token}
          warning={t('tsa.reveal.warning')}
          onClose={() => setRevealed(null)}
        />
      ) : null}
    </div>
  );
}
