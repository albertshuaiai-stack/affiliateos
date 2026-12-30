import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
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
import { LoadingState } from '@/components/feedback/LoadingState';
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
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<ProgramCreateValues>({
    resolver: zodResolver(programCreateSchema),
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
      setSubmitError(isApiError(error) ? error.message : '创建失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">新建 Program</h2>
        </CardTitle>
      </CardHeader>
      <CardContent>
        {activeAccounts.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            没有启用中的平台账号可选，请先创建/启用平台账号。
          </p>
        ) : (
          <form
            onSubmit={(event) => {
              void onSubmit(event);
            }}
            className="grid gap-4 sm:grid-cols-2"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="program-account">平台账号</Label>
              <Select
                id="program-account"
                aria-invalid={errors.networkAccountId ? true : undefined}
                aria-describedby={errors.networkAccountId ? 'program-account-error' : undefined}
                {...register('networkAccountId')}
              >
                <option value="">请选择平台账号</option>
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
              <Label htmlFor="program-name">Program 名称</Label>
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
              <Label htmlFor="program-external">外部 Program ID（可选）</Label>
              <Input id="program-external" maxLength={255} {...register('externalProgramId')} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="program-advertiser">广告主名称（可选）</Label>
              <Input id="program-advertiser" maxLength={200} {...register('advertiserName')} />
            </div>
            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="program-url">Program URL（可选）</Label>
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
                创建 Program
              </Button>
              <Button type="button" variant="outline" onClick={onCancel} disabled={submitting}>
                取消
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
          <p className="text-sm text-muted-foreground">联盟 Program（归属某个平台账号）。</p>
        </div>
        {canManage ? (
          <Button onClick={() => setShowCreate((value) => !value)}>
            {showCreate ? '收起新建表单' : '新建 Program'}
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
          <span>按平台账号筛选</span>
          <Select
            aria-label="按平台账号筛选"
            className="h-8 w-48"
            value={networkAccountId}
            onChange={(event) =>
              setQuery({ networkAccountId: event.target.value || null, page: null })
            }
          >
            <option value="">全部账号</option>
            {accounts.map((account) => (
              <option key={account.id} value={account.id}>
                {account.label}
              </option>
            ))}
          </Select>
        </label>
        <label className="flex items-center gap-2 text-sm">
          <span>按状态筛选</span>
          <Select
            aria-label="按状态筛选"
            className="h-8 w-32"
            value={status}
            onChange={(event) => setQuery({ status: event.target.value || null, page: null })}
          >
            <option value="">全部</option>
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
            <span>包含已归档</span>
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
            清除筛选
          </Button>
        ) : null}
        {!canManage ? (
          <span className="text-xs text-muted-foreground">只读：归档项仅管理者可见。</span>
        ) : null}
      </div>

      {listQuery.isPending ? <LoadingState label="正在加载 Programs…" /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载 Programs 失败'}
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
                  <TableHead>名称</TableHead>
                  <TableHead>平台账号</TableHead>
                  <TableHead>广告主</TableHead>
                  <TableHead>外部 Program ID</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>更新时间</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={7}>
                    {hasFilter ? (
                      <EmptyState
                        title="没有符合条件的结果"
                        description="可以调整或清除筛选条件。"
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
                            清除筛选
                          </Button>
                        }
                      />
                    ) : (
                      <EmptyState
                        title="还没有 Program"
                        description="Program 属于某个平台账号；先创建平台账号，再在这里新建 Program。"
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              新建 Program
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
                          查看详情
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
