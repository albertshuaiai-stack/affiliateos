import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createProgram,
  listNetworkAccounts,
  listPrograms,
  type NetworkAccount,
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
import { programCreateSchema, type ProgramCreateValues } from '@/features/affiliate/schemas';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const PROGRAM_LIST_STATUSES = ['ACTIVE', 'PAUSED', 'ENDED'] as const;

interface CreateProgramFormProps {
  workspaceId: string;
  accounts: NetworkAccount[];
  onDone: () => void;
  onCancel: () => void;
}

function CreateProgramForm({ workspaceId, accounts, onDone, onCancel }: CreateProgramFormProps) {
  const { t } = useI18n();
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<ProgramCreateValues>({
    resolver: localizedZodResolver(programCreateSchema),
    defaultValues: {
      networkAccountId: '',
      name: '',
      externalProgramId: '',
      advertiserName: '',
      programUrl: '',
    },
  });
  const activeAccounts = accounts.filter((account) => account.status === 'ACTIVE');

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      await createProgram(workspaceId, {
        networkAccountId: values.networkAccountId,
        name: values.name,
        externalProgramId: values.externalProgramId.trim() || undefined,
        advertiserName: values.advertiserName.trim() || undefined,
        programUrl: values.programUrl.trim() || undefined,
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
          <h2 className="text-base font-semibold">{t('affiliate.programs.new')}</h2>
        </CardTitle>
      </CardHeader>
      <CardContent>
        {activeAccounts.length === 0 ? (
          <p className="text-sm text-muted-foreground">{t('affiliate.programs.noAccounts')}</p>
        ) : (
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="grid gap-4 sm:grid-cols-2"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="program-account">{t('affiliate.common.networkAccount')}</Label>
              <Select
                id="program-account"
                aria-invalid={errors.networkAccountId ? true : undefined}
                aria-describedby={errors.networkAccountId ? 'program-account-error' : undefined}
                {...register('networkAccountId')}
              >
                <option value="">{t('affiliate.programs.accountPlaceholder')}</option>
                {activeAccounts.map((account) => (
                  <option key={account.id} value={account.id}>
                    {account.label}（{account.networkCode}）
                  </option>
                ))}
              </Select>
              {errors.networkAccountId ? (
                <p id="program-account-error" role="alert" className="text-xs text-destructive">
                  {errors.networkAccountId.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="program-name">{t('affiliate.programs.field.name')}</Label>
              <Input
                id="program-name"
                maxLength={200}
                aria-invalid={errors.name ? true : undefined}
                aria-describedby={errors.name ? 'program-name-error' : undefined}
                {...register('name')}
              />
              {errors.name ? (
                <p id="program-name-error" role="alert" className="text-xs text-destructive">
                  {errors.name.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="program-external">
                {t('affiliate.programs.field.externalOptional')}
              </Label>
              <Input id="program-external" maxLength={255} {...register('externalProgramId')} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="program-advertiser">
                {t('affiliate.programs.field.advertiserOptional')}
              </Label>
              <Input id="program-advertiser" maxLength={200} {...register('advertiserName')} />
            </div>
            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="program-url">{t('affiliate.programs.field.urlOptional')}</Label>
              <Input
                id="program-url"
                maxLength={2048}
                placeholder="https://"
                aria-invalid={errors.programUrl ? true : undefined}
                aria-describedby={errors.programUrl ? 'program-url-error' : undefined}
                {...register('programUrl')}
              />
              {errors.programUrl ? (
                <p id="program-url-error" role="alert" className="text-xs text-destructive">
                  {errors.programUrl.message}
                </p>
              ) : null}
            </div>
            {submitError ? (
              <p
                role="alert"
                className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive sm:col-span-2"
              >
                {submitError}
              </p>
            ) : null}
            <div className="flex gap-2 sm:col-span-2">
              <Button type="submit" loading={submitting}>
                {t('affiliate.programs.submit')}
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

/** Programs 列表（4.3）：分页 + 状态/平台账号筛选，归档项仅 affiliate:manage 可查看（includeArchived）。 */
export function ProgramsPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const networkAccountId = params.get('networkAccountId') ?? '';
  const status = params.get('status') ?? '';
  const includeArchivedParam = params.get('includeArchived') === '1';
  const canManage = useCan('affiliate:manage');
  const includeArchived = canManage && includeArchivedParam;
  const [showCreate, setShowCreate] = useState(false);

  const accountsQuery = useQuery({
    queryKey: queryKeys.affiliate.networkAccounts(ws, { page: 0, size: 100, picker: true }),
    queryFn: () => listNetworkAccounts(ws, { page: 0, size: 100 }),
  });
  const listQuery = useQuery({
    queryKey: queryKeys.affiliate.programs(ws, {
      page,
      size,
      networkAccountId,
      status,
      includeArchived,
    }),
    queryFn: () =>
      listPrograms(ws, {
        page,
        size,
        networkAccountId: networkAccountId || undefined,
        status: status || undefined,
        includeArchived,
      }),
    placeholderData: keepPreviousData,
  });
  const accounts = accountsQuery.data?.items ?? [];
  const accountLabel = (id: string): string =>
    accounts.find((account) => account.id === id)?.label ?? id;
  const hasFilter = networkAccountId !== '' || status !== '' || includeArchivedParam;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold">Programs</h1>
          <p className="text-sm text-muted-foreground">{t('affiliate.programs.desc')}</p>
        </div>
        {canManage ? (
          <Button onClick={() => setShowCreate((value) => !value)}>
            {showCreate ? t('affiliate.common.collapseForm') : t('affiliate.programs.new')}
          </Button>
        ) : null}
      </div>

      {showCreate && canManage ? (
        <CreateProgramForm
          workspaceId={ws}
          accounts={accounts}
          onDone={() => setShowCreate(false)}
          onCancel={() => setShowCreate(false)}
        />
      ) : null}

      <div className="flex flex-wrap items-end gap-3">
        <label className="flex items-center gap-2 text-sm">
          <span>{t('affiliate.programs.filterAccount')}</span>
          <Select
            aria-label={t('affiliate.programs.filterAccount')}
            className="h-8 w-48"
            value={networkAccountId}
            onChange={(event) =>
              setQuery({ networkAccountId: event.target.value || null, page: null })
            }
          >
            <option value="">{t('affiliate.programs.allAccounts')}</option>
            {accounts.map((account) => (
              <option key={account.id} value={account.id}>
                {account.label}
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
            {PROGRAM_LIST_STATUSES.map((option) => (
              <option key={option} value={option}>
                {statusLabel(option)}
              </option>
            ))}
          </Select>
        </label>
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
        {hasFilter || status !== '' ? (
          <Button
            variant="link"
            size="sm"
            onClick={() =>
              setQuery({ networkAccountId: null, status: null, includeArchived: null, page: null })
            }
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

      {listQuery.isPending ? <PageSkeleton label={t('affiliate.programs.loading')} /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={
            isApiError(listQuery.error)
              ? listQuery.error.message
              : t('affiliate.programs.loadFailed')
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
                  <TableHead>{t('affiliate.common.networkAccount')}</TableHead>
                  <TableHead>{t('affiliate.programs.col.advertiser')}</TableHead>
                  <TableHead>{t('affiliate.programs.col.external')}</TableHead>
                  <TableHead>{t('affiliate.common.status')}</TableHead>
                  <TableHead>{t('affiliate.common.updatedAt')}</TableHead>
                  <TableHead>{t('affiliate.common.actions')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={7}>
                    {hasFilter ? (
                      <EmptyState
                        title={t('affiliate.common.emptyFilteredTitle')}
                        description={t('affiliate.common.emptyFilteredDesc')}
                        action={
                          <Button
                            size="sm"
                            variant="outline"
                            onClick={() =>
                              setQuery({
                                networkAccountId: null,
                                status: null,
                                includeArchived: null,
                                page: null,
                              })
                            }
                          >
                            {t('affiliate.common.clearFilter')}
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title={t('affiliate.programs.emptyTitle')}
                        description={t('affiliate.programs.emptyDesc')}
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              {t('affiliate.programs.new')}
                            </Button>
                          ) : undefined
                        }
                      />
                    )}
                  </TableEmpty>
                ) : (
                  listQuery.data.items.map((program) => (
                    <TableRow key={program.id}>
                      <TableCell className="font-medium">{program.name}</TableCell>
                      <TableCell>{accountLabel(program.networkAccountId)}</TableCell>
                      <TableCell>{program.advertiserName ?? '—'}</TableCell>
                      <TableCell className="font-mono text-xs">
                        {program.externalProgramId ?? '—'}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={program.status} />
                      </TableCell>
                      <TableCell className="text-xs whitespace-nowrap">
                        {formatDateTime(program.updatedAt)}
                      </TableCell>
                      <TableCell>
                        <Link
                          to={`/w/${ws}/affiliate/programs/${program.id}`}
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
