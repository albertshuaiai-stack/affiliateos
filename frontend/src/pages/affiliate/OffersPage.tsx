import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import { createOffer, listOffers, listPrograms, type Program } from '@/api/affiliate';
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
import { Textarea } from '@/components/ui/textarea';
import {
  offerCreateSchema,
  parseCountryTokens,
  type OfferCreateValues,
} from '@/features/affiliate/schemas';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { readPageParams, useUrlQuery } from '@/lib/url-state';

const OFFER_LIST_STATUSES = ['ACTIVE', 'PAUSED', 'EXPIRED'] as const;

const EMPTY_OFFER_FORM: OfferCreateValues = {
  programId: '',
  name: '',
  externalOfferId: '',
  description: '',
  landingUrl: '',
  trackingUrl: '',
  termsUrl: '',
  countries: '',
  category: '',
  currency: '',
};

interface CreateOfferFormProps {
  workspaceId: string;
  programs: Program[];
  onDone: () => void;
  onCancel: () => void;
}

function CreateOfferForm({ workspaceId, programs, onDone, onCancel }: CreateOfferFormProps) {
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<OfferCreateValues>({
    resolver: zodResolver(offerCreateSchema),
    defaultValues: EMPTY_OFFER_FORM,
  });
  const availablePrograms = programs.filter((program) => program.status !== 'ARCHIVED');

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setSubmitError(null);
    try {
      await createOffer(workspaceId, {
        programId: values.programId,
        name: values.name,
        externalOfferId: values.externalOfferId.trim() || undefined,
        description: values.description.trim() || undefined,
        landingUrl: values.landingUrl,
        trackingUrl: values.trackingUrl,
        termsUrl: values.termsUrl.trim() || undefined,
        countries: parseCountryTokens(values.countries),
        category: values.category.trim() || undefined,
        currency: values.currency.trim().toUpperCase() || undefined,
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
          <h2 className="text-base font-semibold">新建 Offer</h2>
        </CardTitle>
      </CardHeader>
      <CardContent>
        {availablePrograms.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            没有可用的 Program（不含已归档），请先创建 Program。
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
              <Label htmlFor="offer-program">Program</Label>
              <Select
                id="offer-program"
                aria-invalid={errors.programId ? true : undefined}
                aria-describedby={errors.programId ? 'offer-program-error' : undefined}
                {...register('programId')}
              >
                <option value="">请选择 Program</option>
                {availablePrograms.map((program) => (
                  <option key={program.id} value={program.id}>
                    {program.name}（{program.networkCode}）
                  </option>
                ))}
              </Select>
              {errors.programId ? (
                <p id="offer-program-error" role="alert" className="text-xs text-destructive">
                  {errors.programId.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-name">Offer 名称</Label>
              <Input
                id="offer-name"
                maxLength={200}
                aria-invalid={errors.name ? true : undefined}
                aria-describedby={errors.name ? 'offer-name-error' : undefined}
                {...register('name')}
              />
              {errors.name ? (
                <p id="offer-name-error" role="alert" className="text-xs text-destructive">
                  {errors.name.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-external">外部 Offer ID（可选）</Label>
              <Input id="offer-external" maxLength={255} {...register('externalOfferId')} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-currency">币种（可选）</Label>
              <Input
                id="offer-currency"
                aria-describedby={errors.currency ? 'offer-currency-error' : undefined}
                maxLength={3}
                placeholder="USD"
                {...register('currency')}
              />
              {errors.currency ? (
                <p id="offer-currency-error" role="alert" className="text-xs text-destructive">
                  {errors.currency.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-landing">Landing URL</Label>
              <Input
                id="offer-landing"
                maxLength={2048}
                placeholder="https://"
                aria-invalid={errors.landingUrl ? true : undefined}
                aria-describedby={errors.landingUrl ? 'offer-landing-error' : undefined}
                {...register('landingUrl')}
              />
              {errors.landingUrl ? (
                <p id="offer-landing-error" role="alert" className="text-xs text-destructive">
                  {errors.landingUrl.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-tracking">Tracking URL</Label>
              <Input
                id="offer-tracking"
                maxLength={2048}
                placeholder="https://"
                aria-invalid={errors.trackingUrl ? true : undefined}
                aria-describedby={errors.trackingUrl ? 'offer-tracking-error' : undefined}
                {...register('trackingUrl')}
              />
              {errors.trackingUrl ? (
                <p id="offer-tracking-error" role="alert" className="text-xs text-destructive">
                  {errors.trackingUrl.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-terms">Terms URL（可选）</Label>
              <Input
                id="offer-terms"
                aria-describedby={errors.termsUrl ? 'offer-terms-error' : undefined}
                maxLength={2048}
                placeholder="https://"
                {...register('termsUrl')}
              />
              {errors.termsUrl ? (
                <p id="offer-terms-error" role="alert" className="text-xs text-destructive">
                  {errors.termsUrl.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-countries">适用国家（可选）</Label>
              <Input
                id="offer-countries"
                maxLength={200}
                placeholder="US, GB, DE（ISO-2，逗号分隔）"
                aria-invalid={errors.countries ? true : undefined}
                aria-describedby={errors.countries ? 'offer-countries-error' : undefined}
                {...register('countries')}
              />
              {errors.countries ? (
                <p id="offer-countries-error" role="alert" className="text-xs text-destructive">
                  {errors.countries.message}
                </p>
              ) : null}
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-category">分类（可选）</Label>
              <Input id="offer-category" maxLength={80} {...register('category')} />
            </div>
            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="offer-description">描述（可选）</Label>
              <Textarea
                id="offer-description"
                maxLength={4000}
                rows={2}
                {...register('description')}
              />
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
                创建 Offer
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

/** Offers 列表（4.3）：分页 + Program/状态筛选；归档项仅 affiliate:manage 可查看。 */
export function OffersPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const { page, size } = readPageParams(params);
  const programId = params.get('programId') ?? '';
  const status = params.get('status') ?? '';
  const includeArchivedParam = params.get('includeArchived') === '1';
  const canManage = useCan('affiliate:manage');
  const includeArchived = canManage && includeArchivedParam;
  const [showCreate, setShowCreate] = useState(false);

  const programsQuery = useQuery({
    queryKey: queryKeys.affiliate.programs(ws, { page: 0, size: 100, picker: true }),
    queryFn: () => listPrograms(ws, { page: 0, size: 100 }),
  });
  const listQuery = useQuery({
    queryKey: queryKeys.affiliate.offers(ws, { page, size, programId, status, includeArchived }),
    queryFn: () =>
      listOffers(ws, {
        page,
        size,
        programId: programId || undefined,
        status: status || undefined,
        includeArchived,
      }),
    placeholderData: keepPreviousData,
  });
  const programs = programsQuery.data?.items ?? [];
  const programLabel = (id: string): string =>
    programs.find((program) => program.id === id)?.name ?? id;
  const hasFilter = programId !== '' || status !== '' || includeArchivedParam;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold">Offers</h1>
          <p className="text-sm text-muted-foreground">
            Offer（归属 Program；含落地/追踪链接、国家与佣金规则）。
          </p>
        </div>
        {canManage ? (
          <Button onClick={() => setShowCreate((value) => !value)}>
            {showCreate ? '收起新建表单' : '新建 Offer'}
          </Button>
        ) : null}
      </div>

      {showCreate && canManage ? (
        <CreateOfferForm
          workspaceId={ws}
          programs={programs}
          onDone={() => setShowCreate(false)}
          onCancel={() => setShowCreate(false)}
        />
      ) : null}

      <div className="flex flex-wrap items-end gap-3">
        <label className="flex items-center gap-2 text-sm">
          <span>按 Program 筛选</span>
          <Select
            aria-label="按 Program 筛选"
            className="h-8 w-48"
            value={programId}
            onChange={(event) => setQuery({ programId: event.target.value || null, page: null })}
          >
            <option value="">全部 Program</option>
            {programs.map((program) => (
              <option key={program.id} value={program.id}>
                {program.name}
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
            {OFFER_LIST_STATUSES.map((option) => (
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
        {hasFilter ? (
          <Button
            variant="link"
            size="sm"
            onClick={() =>
              setQuery({ programId: null, status: null, includeArchived: null, page: null })
            }
          >
            清除筛选
          </Button>
        ) : null}
        {!canManage ? (
          <span className="text-xs text-muted-foreground">只读：归档项仅管理者可见。</span>
        ) : null}
      </div>

      {listQuery.isPending ? <PageSkeleton label="正在加载 Offers…" /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载 Offers 失败'}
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
                  <TableHead>Program</TableHead>
                  <TableHead>外部 Offer ID</TableHead>
                  <TableHead>国家</TableHead>
                  <TableHead>币种</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>更新时间</TableHead>
                  <TableHead>操作</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={8}>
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
                                programId: null,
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
                        title="还没有 Offer"
                        description="Offer 需要先有 Program；创建后填写落地页与跟踪链接，并可设置佣金规则。"
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              新建 Offer
                            </Button>
                          ) : undefined
                        }
                      />
                    )}
                  </TableEmpty>
                ) : (
                  listQuery.data.items.map((offer) => (
                    <TableRow key={offer.id}>
                      <TableCell className="font-medium">{offer.name}</TableCell>
                      <TableCell>{programLabel(offer.programId)}</TableCell>
                      <TableCell className="font-mono text-xs">
                        {offer.externalOfferId ?? '—'}
                      </TableCell>
                      <TableCell className="text-xs">{offer.countries.join(' ') || '—'}</TableCell>
                      <TableCell>{offer.currency ?? '—'}</TableCell>
                      <TableCell>
                        <StatusBadge status={offer.status} />
                      </TableCell>
                      <TableCell className="text-xs whitespace-nowrap">
                        {formatDateTime(offer.updatedAt)}
                      </TableCell>
                      <TableCell>
                        <Link
                          to={`/w/${ws}/affiliate/offers/${offer.id}`}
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
