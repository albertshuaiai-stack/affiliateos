import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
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
  const { t } = useI18n();
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<OfferCreateValues>({
    resolver: localizedZodResolver(offerCreateSchema),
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
      setSubmitError(isApiError(error) ? error.message : t('affiliate.common.createFailed'));
    } finally {
      setSubmitting(false);
    }
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('affiliate.offers.new')}</h2>
        </CardTitle>
      </CardHeader>
      <CardContent>
        {availablePrograms.length === 0 ? (
          <p className="text-sm text-muted-foreground">{t('affiliate.offers.noPrograms')}</p>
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
                <option value="">{t('affiliate.offers.programPlaceholder')}</option>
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
              <Label htmlFor="offer-name">{t('affiliate.offer.field.name')}</Label>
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
              <Label htmlFor="offer-external">{t('affiliate.offers.field.externalOptional')}</Label>
              <Input id="offer-external" maxLength={255} {...register('externalOfferId')} />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="offer-currency">{t('affiliate.offers.field.currencyOptional')}</Label>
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
              <Label htmlFor="offer-terms">{t('affiliate.offers.field.termsOptional')}</Label>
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
              <Label htmlFor="offer-countries">
                {t('affiliate.offers.field.countriesOptional')}
              </Label>
              <Input
                id="offer-countries"
                maxLength={200}
                placeholder={t('affiliate.offers.field.countriesPlaceholder')}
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
              <Label htmlFor="offer-category">{t('affiliate.offers.field.categoryOptional')}</Label>
              <Input id="offer-category" maxLength={80} {...register('category')} />
            </div>
            <div className="space-y-1.5 sm:col-span-2">
              <Label htmlFor="offer-description">
                {t('affiliate.offers.field.descriptionOptional')}
              </Label>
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
                {t('affiliate.offers.submit')}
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

/** Offers 列表（4.3）：分页 + Program/状态筛选；归档项仅 affiliate:manage 可查看。 */
export function OffersPage() {
  const { t } = useI18n();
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
          <p className="text-sm text-muted-foreground">{t('affiliate.offers.desc')}</p>
        </div>
        {canManage ? (
          <Button onClick={() => setShowCreate((value) => !value)}>
            {showCreate ? t('affiliate.common.collapseForm') : t('affiliate.offers.new')}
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
          <span>{t('affiliate.offers.filterProgram')}</span>
          <Select
            aria-label={t('affiliate.offers.filterProgram')}
            className="h-8 w-48"
            value={programId}
            onChange={(event) => setQuery({ programId: event.target.value || null, page: null })}
          >
            <option value="">{t('affiliate.offers.allPrograms')}</option>
            {programs.map((program) => (
              <option key={program.id} value={program.id}>
                {program.name}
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
            <span>{t('affiliate.common.includeArchived')}</span>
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
            {t('affiliate.common.clearFilter')}
          </Button>
        ) : null}
        {!canManage ? (
          <span className="text-xs text-muted-foreground">
            {t('affiliate.common.readOnlyArchived')}
          </span>
        ) : null}
      </div>

      {listQuery.isPending ? <PageSkeleton label={t('affiliate.offers.loading')} /> : null}
      {listQuery.isError ? (
        <ErrorState
          message={
            isApiError(listQuery.error) ? listQuery.error.message : t('affiliate.offers.loadFailed')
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
                  <TableHead>Program</TableHead>
                  <TableHead>{t('affiliate.offers.col.external')}</TableHead>
                  <TableHead>{t('affiliate.offers.col.countries')}</TableHead>
                  <TableHead>{t('affiliate.offer.field.currency')}</TableHead>
                  <TableHead>{t('affiliate.common.status')}</TableHead>
                  <TableHead>{t('affiliate.common.updatedAt')}</TableHead>
                  <TableHead>{t('affiliate.common.actions')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {listQuery.data.items.length === 0 ? (
                  <TableEmpty colSpan={8}>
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
                                programId: null,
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
                        title={t('affiliate.offers.emptyTitle')}
                        description={t('affiliate.offers.emptyDesc')}
                        action={
                          canManage ? (
                            <Button size="sm" onClick={() => setShowCreate(true)}>
                              {t('affiliate.offers.new')}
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
