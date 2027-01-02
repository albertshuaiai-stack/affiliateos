import { useState } from 'react';
import { getCurrentLocale, tFor } from '@/i18n';
import { useI18n } from '@/i18n/useI18n';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import {
  createPlacement,
  listPlacements,
  listTrafficSources,
  updatePlacement,
  type Placement,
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
import {
  PLACEMENT_TRANSITIONS,
  PLACEMENT_TYPES,
  statusOptions,
} from '@/features/campaigns/options';
import {
  buildPlacementCreateBody,
  buildPlacementUpdateBody,
  placementCreateDefaults,
  placementCreateSchema,
  placementDefaults,
  placementUpdateSchema,
  type PlacementCreateValues,
  type PlacementUpdateValues,
} from '@/features/campaigns/schemas';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useCampaignLayout } from './CampaignLayout';

function placementError(error: unknown, fallback: string): string {
  if (isApiError(error) && error.code === 'DATA_CONFLICT') {
    return tFor(getCurrentLocale(), 'campaign.common.nameConflict');
  }
  return isApiError(error) ? error.message : fallback;
}

interface PlacementEditRowProps {
  ws: string;
  placement: Placement;
  onDone: () => void;
}

function PlacementEditRow({ ws, placement, onDone }: PlacementEditRowProps) {
  const { t, locale } = useI18n();
  const queryClient = useQueryClient();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [statusDraft, setStatusDraft] = useState(placement.status);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<PlacementUpdateValues>({
    resolver: localizedZodResolver(placementUpdateSchema),
    defaultValues: placementDefaults(placement),
  });
  const options = statusOptions(PLACEMENT_TRANSITIONS, placement.status);

  const onSubmit = handleSubmit(async (values) => {
    setSaving(true);
    setError(null);
    try {
      await updatePlacement(ws, placement.id, {
        ...buildPlacementUpdateBody(values),
        status: statusDraft !== placement.status ? statusDraft : undefined,
      });
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      onDone();
    } catch (caught) {
      setError(placementError(caught, t('affiliate.common.saveFailed')));
    } finally {
      setSaving(false);
    }
  });

  return (
    <TableRow>
      <TableCell colSpan={8}>
        <form
          onSubmit={(event) => {
            void onSubmit(event);
          }}
          className="grid gap-3 sm:grid-cols-4"
          noValidate
        >
          <div className="space-y-1">
            <Label htmlFor={`pl-edit-name-${placement.id}`}>
              {t('campaign.placements.field.nameEdit')}
            </Label>
            <Input
              id={`pl-edit-name-${placement.id}`}
              maxLength={160}
              aria-invalid={errors.name ? true : undefined}
              aria-describedby={errors.name ? `pl-edit-name-${placement.id}-error` : undefined}
              {...register('name')}
            />
            <FieldError id={`pl-edit-name-${placement.id}-error`} message={errors.name?.message} />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`pl-edit-ext-${placement.id}`}>
              {t('campaign.placements.field.externalEdit')}
            </Label>
            <Input
              id={`pl-edit-ext-${placement.id}`}
              maxLength={255}
              aria-invalid={errors.externalPlacementId ? true : undefined}
              aria-describedby={
                errors.externalPlacementId ? `pl-edit-ext-${placement.id}-error` : undefined
              }
              {...register('externalPlacementId')}
            />
            <FieldError
              id={`pl-edit-ext-${placement.id}-error`}
              message={errors.externalPlacementId?.message}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`pl-edit-country-${placement.id}`}>
              {t('campaign.placements.field.countryEdit')}
            </Label>
            <Input
              id={`pl-edit-country-${placement.id}`}
              maxLength={2}
              aria-invalid={errors.country ? true : undefined}
              aria-describedby={
                errors.country ? `pl-edit-country-${placement.id}-error` : undefined
              }
              {...register('country')}
            />
            <FieldError
              id={`pl-edit-country-${placement.id}-error`}
              message={errors.country?.message}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`pl-edit-status-${placement.id}`}>
              {t('campaign.placements.field.statusEdit')}
            </Label>
            <Select
              id={`pl-edit-status-${placement.id}`}
              value={statusDraft}
              onChange={(event) => setStatusDraft(event.target.value)}
            >
              <option value={placement.status}>
                {statusLabel(placement.status, locale)}
                {t('campaign.common.currentSuffix')}
              </option>
              {options.map((option) => (
                <option key={option} value={option}>
                  {statusLabel(option, locale)}
                </option>
              ))}
            </Select>
          </div>
          {error ? (
            <p role="alert" className="text-sm text-destructive sm:col-span-4">
              {error}
            </p>
          ) : null}
          <div className="flex gap-2 sm:col-span-4">
            <Button type="submit" size="sm" loading={saving}>
              {t('affiliate.common.save')}
            </Button>
            <Button type="button" size="sm" variant="outline" onClick={onDone}>
              {t('affiliate.common.cancel')}
            </Button>
          </div>
        </form>
      </TableCell>
    </TableRow>
  );
}

/** Campaign → Placements Tab（4.4）：列表/创建/编辑（名字同 campaign 唯一）/状态（ACTIVE↔PAUSED→ARCHIVED）/归档确认。 */
export function CampaignPlacementsPage() {
  const { t } = useI18n();
  const { ws, campaign } = useCampaignLayout();
  const canManage = useCan('campaigns:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [editingId, setEditingId] = useState<string | null>(null);
  const [archiveTarget, setArchiveTarget] = useState<Placement | null>(null);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);
  const [rowError, setRowError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);

  const placementsQuery = useQuery({
    queryKey: queryKeys.campaigns.placements(ws, campaign.id),
    queryFn: () => listPlacements(ws, campaign.id),
  });
  const sourcesQuery = useQuery({
    queryKey: queryKeys.trafficSources(ws),
    queryFn: () => listTrafficSources(ws),
    staleTime: 5 * 60_000,
  });
  const activeSources = (sourcesQuery.data ?? []).filter((source) => source.status === 'ACTIVE');
  const campaignArchived = campaign.status === 'ARCHIVED';

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<PlacementCreateValues>({
    resolver: localizedZodResolver(placementCreateSchema),
    defaultValues: placementCreateDefaults,
  });

  const onSubmit = handleSubmit(async (values) => {
    setCreating(true);
    setCreateError(null);
    try {
      await createPlacement(ws, campaign.id, buildPlacementCreateBody(values));
      await queryClient.invalidateQueries({
        queryKey: queryKeys.campaigns.placements(ws, campaign.id),
      });
      reset(placementCreateDefaults);
      toast.success(t('campaign.placements.created'));
    } catch (error) {
      setCreateError(placementError(error, t('campaign.placements.createFailed')));
    } finally {
      setCreating(false);
    }
  });

  const confirmArchive = async () => {
    if (!archiveTarget) return;
    setArchiving(true);
    setArchiveError(null);
    try {
      await updatePlacement(ws, archiveTarget.id, { status: 'ARCHIVED' });
      await queryClient.invalidateQueries({
        queryKey: queryKeys.campaigns.placements(ws, campaign.id),
      });
      toast.success(t('campaign.placements.archivedToast'));
      setArchiveTarget(null);
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : t('affiliate.common.archiveFailed'));
    } finally {
      setArchiving(false);
    }
  };

  return (
    <div className="space-y-4">
      {canManage && !campaignArchived ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">{t('campaign.placements.createTitle')}</h2>
            </CardTitle>
            <p className="text-sm text-muted-foreground">{t('campaign.placements.createDesc')}</p>
          </CardHeader>
          <CardContent className="space-y-3">
            <form
              onSubmit={(event) => {
                void onSubmit(event);
              }}
              className="grid gap-3 sm:grid-cols-5"
              noValidate
            >
              <div className="space-y-1">
                <Label htmlFor="pl-source">{t('campaign.common.trafficSource')}</Label>
                <Select
                  id="pl-source"
                  aria-invalid={errors.sourceId ? true : undefined}
                  aria-describedby={errors.sourceId ? 'pl-source-error' : undefined}
                  {...register('sourceId')}
                >
                  <option value="">{t('campaign.placements.sourcePlaceholder')}</option>
                  {activeSources.map((source) => (
                    <option key={source.id} value={source.id}>
                      {source.code} · {source.name}
                    </option>
                  ))}
                </Select>
                <FieldError id="pl-source-error" message={errors.sourceId?.message} />
              </div>
              <div className="space-y-1">
                <Label htmlFor="pl-name">{t('campaign.placements.field.name')}</Label>
                <Input
                  id="pl-name"
                  maxLength={160}
                  aria-invalid={errors.name ? true : undefined}
                  aria-describedby={errors.name ? 'pl-name-error' : undefined}
                  {...register('name')}
                />
                <FieldError id="pl-name-error" message={errors.name?.message} />
              </div>
              <div className="space-y-1">
                <Label htmlFor="pl-type">{t('campaign.placements.field.type')}</Label>
                <Select id="pl-type" {...register('placementType')}>
                  {PLACEMENT_TYPES.map((type) => (
                    <option key={type} value={type}>
                      {type}
                    </option>
                  ))}
                </Select>
              </div>
              <div className="space-y-1">
                <Label htmlFor="pl-ext">{t('campaign.placements.field.externalOptional')}</Label>
                <Input
                  id="pl-ext"
                  maxLength={255}
                  aria-invalid={errors.externalPlacementId ? true : undefined}
                  aria-describedby={errors.externalPlacementId ? 'pl-ext-error' : undefined}
                  {...register('externalPlacementId')}
                />
                <FieldError id="pl-ext-error" message={errors.externalPlacementId?.message} />
              </div>
              <div className="space-y-1">
                <Label htmlFor="pl-country">{t('campaign.placements.field.countryOptional')}</Label>
                <Input
                  id="pl-country"
                  maxLength={2}
                  placeholder="ISO-2"
                  aria-invalid={errors.country ? true : undefined}
                  aria-describedby={errors.country ? 'pl-country-error' : undefined}
                  {...register('country')}
                />
                <FieldError id="pl-country-error" message={errors.country?.message} />
              </div>
              <div className="sm:col-span-5">
                <Button type="submit" loading={creating}>
                  {t('campaign.placements.submit')}
                </Button>
              </div>
            </form>
            <FieldError id="createError-error" message={createError ?? undefined} />
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {campaignArchived
            ? t('campaign.placements.archivedNote')
            : t('campaign.placements.readOnly')}
        </p>
      )}

      {placementsQuery.isPending ? (
        <PageSkeleton label={t('campaign.placements.loading')} />
      ) : placementsQuery.isError ? (
        <ErrorState
          message={
            isApiError(placementsQuery.error)
              ? placementsQuery.error.message
              : t('campaign.placements.loadFailed')
          }
          onRetry={() => {
            void placementsQuery.refetch();
          }}
        />
      ) : (
        <>
          {rowError ? (
            <p role="alert" className="text-sm text-destructive">
              {rowError}
            </p>
          ) : null}
          <TableWrapper>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>{t('affiliate.common.name')}</TableHead>
                  <TableHead>{t('campaign.placements.col.source')}</TableHead>
                  <TableHead>{t('campaign.placements.col.type')}</TableHead>
                  <TableHead>{t('campaign.placements.col.externalId')}</TableHead>
                  <TableHead>Country</TableHead>
                  <TableHead>{t('campaign.common.status')}</TableHead>
                  <TableHead>{t('campaign.common.updatedAt')}</TableHead>
                  <TableHead>{t('campaign.common.actions')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {placementsQuery.data && placementsQuery.data.length > 0 ? (
                  placementsQuery.data.flatMap((placement) => {
                    const rows = [
                      <TableRow key={placement.id}>
                        <TableCell className="font-medium">{placement.name}</TableCell>
                        <TableCell>{placement.sourceCode}</TableCell>
                        <TableCell>{placement.placementType}</TableCell>
                        <TableCell className="font-mono text-xs">
                          {textOrDash(placement.externalPlacementId)}
                        </TableCell>
                        <TableCell>{textOrDash(placement.country)}</TableCell>
                        <TableCell>
                          <CampaignStatusBadge status={placement.status} />
                        </TableCell>
                        <TableCell className="whitespace-nowrap">
                          {formatDateTime(placement.updatedAt)}
                        </TableCell>
                        <TableCell>
                          {canManage && placement.status !== 'ARCHIVED' ? (
                            <div className="flex flex-wrap items-center gap-2">
                              <Button
                                size="sm"
                                variant="outline"
                                onClick={() =>
                                  setEditingId(editingId === placement.id ? null : placement.id)
                                }
                              >
                                {editingId === placement.id
                                  ? t('campaign.placements.collapseEdit')
                                  : t('campaign.common.edit')}
                              </Button>
                              {!campaignArchived ? (
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => {
                                    setRowError(null);
                                    setArchiveError(null);
                                    setArchiveTarget(placement);
                                  }}
                                >
                                  {t('campaign.common.archive')}
                                </Button>
                              ) : null}
                            </div>
                          ) : (
                            <span className="text-xs text-muted-foreground">
                              {placement.status === 'ARCHIVED'
                                ? t('campaign.common.archivedFinal')
                                : !canManage
                                  ? t('campaign.common.readOnlyShort')
                                  : t('campaign.common.campaignArchived')}
                            </span>
                          )}
                        </TableCell>
                      </TableRow>,
                    ];
                    if (editingId === placement.id) {
                      rows.push(
                        <PlacementEditRow
                          key={`${placement.id}-edit`}
                          ws={ws}
                          placement={placement}
                          onDone={() => setEditingId(null)}
                        />,
                      );
                    }
                    return rows;
                  })
                ) : (
                  <TableEmpty colSpan={8}>
                    <EmptyState
                      title={t('campaign.placements.emptyTitle')}
                      description={t('campaign.placements.emptyDesc')}
                      action={
                        canManage && !campaignArchived ? (
                          <Button
                            size="sm"
                            onClick={() => document.getElementById('pl-name')?.focus()}
                          >
                            {t('campaign.placements.createTitle')}
                          </Button>
                        ) : undefined
                      }
                    />
                  </TableEmpty>
                )}
              </TableBody>
            </Table>
          </TableWrapper>
        </>
      )}

      <ConfirmDialog
        open={archiveTarget !== null}
        title={t('campaign.placements.archiveTitle')}
        description={t('campaign.placements.archiveDesc', { name: archiveTarget?.name ?? '' })}
        confirmLabel={t('campaign.common.archive')}
        danger
        pending={archiving}
        error={archiveError}
        onCancel={() => {
          if (archiving) return;
          setArchiveTarget(null);
          setArchiveError(null);
        }}
        onConfirm={() => {
          void confirmArchive();
        }}
      />
    </div>
  );
}
