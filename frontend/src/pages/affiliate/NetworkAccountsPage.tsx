import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createNetworkAccount,
  listAffiliateNetworks,
  listNetworkAccounts,
  type AffiliateNetwork,
} from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { Pagination } from '@/components/Pagination';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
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
import {
  networkAccountCreateSchema,
  type NetworkAccountCreateValues,
} from '@/features/affiliate/schemas';
import {
  ACCOUNT_STATUSES,
  credentialStatusLabel,
  syncStatusLabel,
} from '@/features/affiliate/options';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

interface CreateAccountFormProps {
  workspaceId: string;
  networks: AffiliateNetwork[];
  onDone: () => void;
  onCancel: () => void;
}

function CreateAccountForm({ workspaceId, networks, onDone, onCancel }: CreateAccountFormProps) {
  const { t } = useI18n();
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<NetworkAccountCreateValues>({
    resolver: localizedZodResolver(networkAccountCreateSchema),
    defaultValues: { networkId: '', label: '', externalAccountId: '' },
  });
  const activeNetworks = networks.filter((network) => network.status === 'ACTIVE');

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      await createNetworkAccount(workspaceId, {
        networkId: values.networkId,
        label: values.label,
        externalAccountId: values.externalAccountId.trim() || undefined,
      });
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      onDone();
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : t('affiliate.common.createFailed'));
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('affiliate.accounts.createTitle')}</h2>
        </CardTitle>
      </CardHeader>
      <CardContent>
        {activeNetworks.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            {t('affiliate.accounts.noActiveNetworks')}
          </p>
        ) : (
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="grid gap-4 sm:grid-cols-3"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="account-network">{t('affiliate.common.network')}</Label>
              <Select
                id="account-network"
                aria-invalid={errors.networkId ? true : undefined}
                aria-describedby={errors.networkId ? 'account-network-error' : undefined}
                {...register('networkId')}
              >
                <option value="">{t('affiliate.accounts.field.networkPlaceholder')}</option>
                {activeNetworks.map((network) => (
                  <option key={network.id} value={network.id}>
                    {network.name}（{network.code}）
                  </option>
                ))}
              </Select>
              {errors.networkId ? (
                <p id="account-network-error" role="alert" className="text-xs text-destructive">
                  {errors.networkId.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="account-label">{t('affiliate.common.accountName')}</Label>
              <Input
                id="account-label"
                maxLength={120}
                aria-invalid={errors.label ? true : undefined}
                aria-describedby={errors.label ? 'account-label-error' : undefined}
                {...register('label')}
              />
              {errors.label ? (
                <p id="account-label-error" role="alert" className="text-xs text-destructive">
                  {errors.label.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="account-external">
                {t('affiliate.common.externalAccountIdOptional')}
              </Label>
              <Input
                id="account-external"
                maxLength={255}
                aria-invalid={errors.externalAccountId ? true : undefined}
                aria-describedby={errors.externalAccountId ? 'account-external-error' : undefined}
                {...register('externalAccountId')}
              />
              {errors.externalAccountId ? (
                <p id="account-external-error" role="alert" className="text-xs text-destructive">
                  {errors.externalAccountId.message}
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
            <div className="flex gap-2 sm:col-span-3">
              <Button type="submit" loading={submitting}>
                {t('affiliate.accounts.submit')}
              </Button>
              <Button type="button" variant="outline" onClick={onCancel} disabled={submitting}>
                {t('affiliate.common.cancel')}
              </Button>
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  );
}

/** 平台账号列表（4.3）：分页/筛选入 URL；凭证状态与写作仅 affiliate:credentials_manage（仅 OWNER）可见。 */
export function NetworkAccountsPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const networkId = params.get('networkId') ?? '';
  const status = params.get('status') ?? '';
  const canManage = useCan('affiliate:manage');
  const canCredentials = useCan('affiliate:credentials_manage');
  const [showCreate, setShowCreate] = useState(false);

  const networksQuery = useQuery({
    queryKey: queryKeys.affiliate.networks(ws, ''),
    queryFn: () => listAffiliateNetworks(ws),
  });
  const listQuery = useQuery({
    queryKey: queryKeys.affiliate.networkAccounts(ws, { page, size, networkId, status }),
    queryFn: () =>
      listNetworkAccounts(ws, {
        page,
        size,
        networkId: networkId || undefined,
        status: status || undefined,
      }),
    placeholderData: keepPreviousData,
  });
  const hasFilter = networkId !== '' || status !== '';
  const columnCount = canCredentials ? 8 : 7;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold">{t('affiliate.common.networkAccount')}</h1>
          <p className="text-sm text-muted-foreground">{t('affiliate.accounts.desc')}</p>
        </div>
        {canManage ? (
          <Button onClick={() => setShowCreate((value) => !value)}>
            {showCreate ? t('affiliate.common.collapseForm') : t('affiliate.accounts.new')}
          </Button>
        ) : null}
      </div>

      {showCreate && canManage && networksQuery.isSuccess ? (
        <CreateAccountForm
          workspaceId={ws}
          networks={networksQuery.data}
          onDone={() => setShowCreate(false)}
          onCancel={() => setShowCreate(false)}
        />
      ) : null}

      <div className="flex flex-wrap items-end gap-3">
        <label className="flex items-center gap-2 text-sm">
          <span>{t('affiliate.accounts.filterNetwork')}</span>
          <Select
            aria-label={t('affiliate.accounts.filterNetwork')}
            className="h-8 w-44"
            value={networkId}
            onChange={(event) => setQuery({ networkId: event.target.value || null, page: null })}
          >
            <option value="">{t('affiliate.accounts.allNetworks')}</option>
            {(networksQuery.data ?? []).map((network) => (
              <option key={network.id} value={network.id}>
                {network.name}
              </option>
            ))}
          </Select>
        </label>
        <label className="flex items-center gap-2 text-sm">
          <span>{t('affiliate.common.statusFilter')}</span>
          <Select
            aria-label={t('affiliate.common.statusFilter')}
            className="h-8 w-32"
            value={status}
            onChange={(event) => setQuery({ status: event.target.value || null, page: null })}
          >
            <option value="">{t('affiliate.common.all')}</option>
            {ACCOUNT_STATUSES.map((option) => (
              <option key={option} value={option}>
                {statusLabel(option)}
              </option>
            ))}
          </Select>
        </label>
        {hasFilter ? (
          <Button
            variant="link"
            size="sm"
            onClick={() => setQuery({ networkId: null, status: null, page: null })}
          >
            {t('affiliate.common.clearFilter')}
          </Button>
        ) : null}
      </div>

      {listQuery.isPending ? <PageSkeleton label={t('affiliate.accounts.loading')} /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={
            isApiError(listQuery.error)
              ? listQuery.error.message
              : t('affiliate.accounts.loadFailed')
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
                  <TableHead>{t('affiliate.common.name')}</TableHead>
                  <TableHead>{t('affiliate.common.network')}</TableHead>
                  <TableHead>{t('affiliate.common.externalAccountId')}</TableHead>
                  <TableHead>{t('affiliate.common.status')}</TableHead>
                  {canCredentials ? (
                    <TableHead>{t('affiliate.common.credentials')}</TableHead>
                  ) : null}
                  <TableHead>{t('affiliate.accounts.col.sync')}</TableHead>
                  <TableHead>{t('affiliate.common.updatedAt')}</TableHead>
                  <TableHead>{t('affiliate.common.actions')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={columnCount}>
                    {hasFilter ? (
                      <EmptyState
                        title={t('affiliate.common.emptyFilteredTitle')}
                        description={t('affiliate.common.emptyFilteredDesc')}
                        action={
                          <Button
                            size="sm"
                            variant="outline"
                            onClick={() => setQuery({ networkId: null, status: null, page: null })}
                          >
                            {t('affiliate.common.clearFilter')}
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title={t('affiliate.accounts.emptyTitle')}
                        description={t('affiliate.accounts.emptyDesc')}
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              {t('affiliate.accounts.new')}
                            </Button>
                          ) : undefined
                        }
                      />
                    )}
                  </TableEmpty>
                ) : (
                  listQuery.data.items.map((account) => (
                    <TableRow key={account.id}>
                      <TableCell className="font-medium">{account.label}</TableCell>
                      <TableCell className="font-mono text-xs">{account.networkCode}</TableCell>
                      <TableCell className="font-mono text-xs">
                        {account.externalAccountId ?? '—'}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={account.status} />
                      </TableCell>
                      {canCredentials ? (
                        <TableCell>{credentialStatusLabel(account.credentialStatus)}</TableCell>
                      ) : null}
                      <TableCell className="text-xs text-muted-foreground">
                        {syncStatusLabel(account.syncStatus)}
                      </TableCell>
                      <TableCell className="text-xs whitespace-nowrap">
                        {formatDateTime(account.updatedAt)}
                      </TableCell>
                      <TableCell>
                        <Link
                          to={`/w/${ws}/affiliate/accounts/${account.id}`}
                          className="text-sm text-primary underline-offset-4 hover:underline"
                        >
                          {t('affiliate.common.viewDetail')}
                        </Link>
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
    </div>
  );
}
