import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import {
  createTrackingLink,
  listPlacements,
  listTrackingLinks,
  listTrafficSources,
  updateTrackingLink,
  type TrackingLink,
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
  TRACKING_LINK_TRANSITIONS,
  absoluteShortUrl,
  statusOptions,
} from '@/features/campaigns/options';
import {
  buildTrackingLinkCreateBody,
  buildTrackingLinkUpdateBody,
  hostAllowed,
  trackingLinkCreateDefaults,
  trackingLinkCreateSchema,
  trackingLinkDefaults,
  trackingLinkUpdateSchema,
  type TrackingLinkCreateValues,
  type TrackingLinkUpdateValues,
} from '@/features/campaigns/schemas';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useCampaignLayout } from './CampaignLayout';

function CopyButton({ text, label }: { text: string; label?: string }) {
  const { t } = useI18n();
  const [copied, setCopied] = useState(false);
  const toast = useToast();
  const copy = async () => {
    try {
      if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(text);
        setCopied(true);
        window.setTimeout(() => setCopied(false), 2000);
        return;
      }
      throw new Error('clipboard unavailable');
    } catch {
      // 复制降级（小舍 P2）：不静默失败，提示手动复制
      setCopied(false);
      toast.error(t('campaign.tl.copyFailed'));
    }
  };
  return (
    <Button size="sm" variant="outline" onClick={() => void copy()}>
      {copied ? t('campaign.tl.copied') : (label ?? t('campaign.tl.copy'))}
    </Button>
  );
}

/** 创建成功后的短链展示（短链 fast-path：origin + shortPath = /api/v1/t/{shortCode}，仅 ACTIVE 时 302）。 */
function ShortLinkResult({ link }: { link: TrackingLink }) {
  const { t } = useI18n();
  const shortUrl = absoluteShortUrl(link.shortPath);
  return (
    <div
      role="status"
      className="space-y-2 rounded-md border border-success/30 bg-success/10 p-3 text-sm"
    >
      <p className="font-medium">{t('campaign.tl.createdNote')}</p>
      <div className="space-y-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground">shortPath：</span>
          <code className="font-mono text-xs break-all">{link.shortPath}</code>
          <CopyButton text={shortUrl} label={t('campaign.tl.copyShort')} />
          <a
            href={link.shortPath}
            target="_blank"
            rel="noopener noreferrer"
            title={t('campaign.tl.openTitle')}
            className="text-xs text-primary underline-offset-4 hover:underline"
          >
            {t('campaign.tl.open')}
          </a>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground">{t('campaign.tl.shortUrlLabel')}</span>
          <code className="font-mono text-xs break-all">{shortUrl}</code>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground">finalUrl：</span>
          <code className="font-mono text-xs break-all">{link.finalUrl}</code>
          <CopyButton text={link.finalUrl} label={t('campaign.tl.copyFinal')} />
        </div>
      </div>
      <p className="text-xs text-muted-foreground">{t('campaign.tl.shortNote')}</p>
    </div>
  );
}

interface TrackingLinkEditRowProps {
  ws: string;
  link: TrackingLink;
  campaignArchived: boolean;
  onDone: () => void;
}

function TrackingLinkEditRow({ ws, link, campaignArchived, onDone }: TrackingLinkEditRowProps) {
  const { t } = useI18n();
  const queryClient = useQueryClient();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<TrackingLinkUpdateValues>({
    resolver: localizedZodResolver(trackingLinkUpdateSchema),
    defaultValues: trackingLinkDefaults(link),
  });

  const onSubmit = handleSubmit(async (values) => {
    setSaving(true);
    setError(null);
    try {
      await updateTrackingLink(ws, link.id, buildTrackingLinkUpdateBody(values));
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      onDone();
    } catch (caught) {
      setError(isApiError(caught) ? caught.message : t('affiliate.common.saveFailed'));
    } finally {
      setSaving(false);
    }
  });

  return (
    <TableRow>
      <TableCell colSpan={6}>
        <form
          onSubmit={(event) => {
            void onSubmit(event);
          }}
          className="grid gap-3 sm:grid-cols-3"
          noValidate
        >
          <div className="space-y-1 sm:col-span-3">
            <Label htmlFor={`tl-edit-dest-${link.id}`}>
              {t('campaign.tl.field.destinationEdit')}
            </Label>
            <Input
              id={`tl-edit-dest-${link.id}`}
              aria-invalid={errors.destinationUrl ? true : undefined}
              aria-describedby={errors.destinationUrl ? `tl-edit-dest-${link.id}-error` : undefined}
              {...register('destinationUrl')}
            />
            <FieldError
              id={`tl-edit-dest-${link.id}-error`}
              message={errors.destinationUrl?.message}
            />
          </div>
          {(
            [
              ['utmSource', t('campaign.tl.utm.sourceEdit')],
              ['utmMedium', t('campaign.tl.utm.mediumEdit')],
              ['utmCampaign', t('campaign.tl.utm.campaignEdit')],
              ['utmContent', t('campaign.tl.utm.contentEdit')],
              ['utmTerm', t('campaign.tl.utm.termEdit')],
            ] as const
          ).map(([field, label]) => (
            <div key={field} className="space-y-1">
              <Label htmlFor={`tl-edit-${field}-${link.id}`}>{label}</Label>
              <Input
                id={`tl-edit-${field}-${link.id}`}
                maxLength={200}
                aria-invalid={errors[field] ? true : undefined}
                aria-describedby={errors[field] ? `tl-edit-${field}-${link.id}-error` : undefined}
                {...register(field)}
              />
              <FieldError
                id={`tl-edit-${field}-${link.id}-error`}
                message={errors[field]?.message}
              />
            </div>
          ))}
          {error ? (
            <p role="alert" className="text-sm text-destructive sm:col-span-3">
              {error}
            </p>
          ) : null}
          <div className="flex gap-2 sm:col-span-3">
            <Button type="submit" size="sm" loading={saving}>
              {t('affiliate.common.save')}
            </Button>
            <Button type="button" size="sm" variant="outline" onClick={onDone}>
              {t('affiliate.common.cancel')}
            </Button>
            <span className="self-center text-xs text-muted-foreground">
              {campaignArchived ? t('campaign.tl.archivedPut409') : t('campaign.tl.editHint')}
            </span>
          </div>
        </form>
      </TableCell>
    </TableRow>
  );
}

/** Campaign → Tracking Links Tab（4.4；设计 §5.1 G/H）：创建/编辑/禁用/启用/归档 + 短链展示（fast-path）。 */
export function CampaignTrackingLinksPage() {
  const { t, locale } = useI18n();
  const { ws, campaign, offer } = useCampaignLayout();
  const canManage = useCan('campaigns:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [created, setCreated] = useState<TrackingLink | null>(null);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [archiveTarget, setArchiveTarget] = useState<TrackingLink | null>(null);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);
  const [rowError, setRowError] = useState<string | null>(null);
  const [createError, setCreateError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);

  const linksQuery = useQuery({
    queryKey: queryKeys.campaigns.trackingLinks(ws, campaign.id),
    queryFn: () => listTrackingLinks(ws, campaign.id),
  });
  const placementsQuery = useQuery({
    queryKey: queryKeys.campaigns.placements(ws, campaign.id),
    queryFn: () => listPlacements(ws, campaign.id),
  });
  const sourcesQuery = useQuery({
    queryKey: queryKeys.trafficSources(ws),
    queryFn: () => listTrafficSources(ws),
    staleTime: 5 * 60_000,
  });

  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors },
  } = useForm<TrackingLinkCreateValues>({
    resolver: localizedZodResolver(trackingLinkCreateSchema),
    defaultValues: trackingLinkCreateDefaults,
  });

  const onSubmit = handleSubmit(async (values) => {
    if (!hostAllowed(values.destinationUrl, offer)) {
      setError('destinationUrl', {
        message: t('campaign.tl.hostError'),
      });
      return;
    }
    setCreating(true);
    setCreateError(null);
    try {
      const link = await createTrackingLink(ws, campaign.id, buildTrackingLinkCreateBody(values));
      await queryClient.invalidateQueries({
        queryKey: queryKeys.campaigns.trackingLinks(ws, campaign.id),
      });
      setCreated(link);
      reset(trackingLinkCreateDefaults);
      toast.success(t('campaign.tl.created'));
    } catch (error) {
      setCreateError(isApiError(error) ? error.message : t('campaign.tl.createFailed'));
    } finally {
      setCreating(false);
    }
  });

  const changeStatus = async (link: TrackingLink, status: string) => {
    setRowError(null);
    try {
      await updateTrackingLink(ws, link.id, { status });
      await queryClient.invalidateQueries({
        queryKey: queryKeys.campaigns.trackingLinks(ws, campaign.id),
      });
      toast.success(t('campaign.tl.statusUpdated', { status: statusLabel(status, locale) }));
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.campaigns.trackingLinks(ws, campaign.id),
        });
      }
      setRowError(isApiError(error) ? error.message : t('campaign.tl.statusUpdateFailed'));
    }
  };

  const confirmArchive = async () => {
    if (!archiveTarget) return;
    setArchiving(true);
    setArchiveError(null);
    try {
      await updateTrackingLink(ws, archiveTarget.id, { status: 'ARCHIVED' });
      await queryClient.invalidateQueries({
        queryKey: queryKeys.campaigns.trackingLinks(ws, campaign.id),
      });
      toast.success(t('campaign.tl.archivedToast'));
      setArchiveTarget(null);
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : t('affiliate.common.archiveFailed'));
    } finally {
      setArchiving(false);
    }
  };

  const placements = (placementsQuery.data ?? []).filter(
    (placement) => placement.status !== 'ARCHIVED',
  );
  const sources = (sourcesQuery.data ?? []).filter((source) => source.status === 'ACTIVE');
  const campaignArchived = campaign.status === 'ARCHIVED';

  return (
    <div className="space-y-4">
      {canManage && !campaignArchived ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">{t('campaign.tl.createTitle')}</h2>
            </CardTitle>
            <p className="text-sm text-muted-foreground">
              {t('campaign.tl.createDesc1')} {t('campaign.tl.createDesc2')}
            </p>
          </CardHeader>
          <CardContent className="space-y-3">
            <form
              onSubmit={(event) => {
                void onSubmit(event);
              }}
              className="grid gap-3 sm:grid-cols-3"
              noValidate
            >
              <div className="space-y-1 sm:col-span-3">
                <Label htmlFor="tl-dest">Destination URL</Label>
                <Input
                  id="tl-dest"
                  placeholder={
                    offer
                      ? t('campaign.tl.hostPlaceholder', { url: offer.landingUrl })
                      : 'https://…'
                  }
                  aria-invalid={errors.destinationUrl ? true : undefined}
                  aria-describedby={errors.destinationUrl ? 'tl-dest-error' : undefined}
                  {...register('destinationUrl')}
                />
                <FieldError id="tl-dest-error" message={errors.destinationUrl?.message} />
              </div>
              {(
                [
                  ['utmSource', t('campaign.tl.utm.sourceOptional')],
                  ['utmMedium', t('campaign.tl.utm.mediumOptional')],
                  ['utmCampaign', t('campaign.tl.utm.campaignOptional')],
                  ['utmContent', t('campaign.tl.utm.contentOptional')],
                  ['utmTerm', t('campaign.tl.utm.termOptional')],
                ] as const
              ).map(([field, label]) => (
                <div key={field} className="space-y-1">
                  <Label htmlFor={`tl-${field}`}>{label}</Label>
                  <Input
                    id={`tl-${field}`}
                    maxLength={200}
                    aria-invalid={errors[field] ? true : undefined}
                    aria-describedby={errors[field] ? `tl-${field}-error` : undefined}
                    {...register(field)}
                  />
                  <FieldError id={`tl-${field}-error`} message={errors[field]?.message} />
                </div>
              ))}
              <div className="space-y-1">
                <Label htmlFor="tl-placement">{t('campaign.tl.placementOptional')}</Label>
                <Select id="tl-placement" {...register('placementId')}>
                  <option value="">{t('campaign.tl.none')}</option>
                  {placements.map((placement) => (
                    <option key={placement.id} value={placement.id}>
                      {placement.name}（{placement.placementType}）
                    </option>
                  ))}
                </Select>
              </div>
              <div className="space-y-1">
                <Label htmlFor="tl-source">{t('campaign.tl.sourceOptional')}</Label>
                <Select id="tl-source" {...register('trafficSourceId')}>
                  <option value="">{t('campaign.tl.none')}</option>
                  {sources.map((source) => (
                    <option key={source.id} value={source.id}>
                      {source.code} · {source.name}
                    </option>
                  ))}
                </Select>
              </div>
              <div className="sm:col-span-3">
                <Button type="submit" loading={creating}>
                  {t('campaign.tl.submit')}
                </Button>
              </div>
            </form>
            <FieldError id="createError-error" message={createError ?? undefined} />
            {created ? <ShortLinkResult link={created} /> : null}
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {campaignArchived ? t('campaign.tl.archivedNote') : t('campaign.tl.readOnly')}
        </p>
      )}

      {linksQuery.isPending ? (
        <PageSkeleton label={t('campaign.tl.loading')} />
      ) : linksQuery.isError ? (
        <ErrorState
          message={
            isApiError(linksQuery.error) ? linksQuery.error.message : t('campaign.tl.loadFailed')
          }
          onRetry={() => {
            void linksQuery.refetch();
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
                  <TableHead>{t('campaign.tl.col.shortLink')}</TableHead>
                  <TableHead>{t('campaign.common.status')}</TableHead>
                  <TableHead>Destination / finalUrl</TableHead>
                  <TableHead>UTM</TableHead>
                  <TableHead>{t('affiliate.common.createdAt')}</TableHead>
                  <TableHead>{t('campaign.common.actions')}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {linksQuery.data && linksQuery.data.length > 0 ? (
                  linksQuery.data.flatMap((link) => {
                    const rows = [
                      <TableRow key={link.id}>
                        <TableCell>
                          <div className="font-mono text-xs">{link.shortCode}</div>
                          <div className="font-mono text-xs text-muted-foreground">
                            {link.shortPath}
                          </div>
                          {link.status === 'ACTIVE' ? (
                            <a
                              href={link.shortPath}
                              target="_blank"
                              rel="noopener noreferrer"
                              className="text-xs text-primary underline-offset-4 hover:underline"
                            >
                              {t('campaign.tl.openRow')}
                            </a>
                          ) : null}
                        </TableCell>
                        <TableCell>
                          <CampaignStatusBadge status={link.status} />
                        </TableCell>
                        <TableCell className="max-w-72">
                          <div className="truncate font-mono text-xs" title={link.destinationUrl}>
                            {link.destinationUrl}
                          </div>
                          <div
                            className="truncate font-mono text-xs text-muted-foreground"
                            title={link.finalUrl}
                          >
                            {link.finalUrl}
                          </div>
                        </TableCell>
                        <TableCell className="text-xs">
                          {[
                            ['utm_source', link.utmSource],
                            ['utm_medium', link.utmMedium],
                            ['utm_campaign', link.utmCampaign],
                            ['utm_content', link.utmContent],
                            ['utm_term', link.utmTerm],
                          ]
                            .filter(([, value]) => value !== null && value !== '')
                            .map(([name, value]) => `${name}=${value}`)
                            .join(' · ') || '—'}
                        </TableCell>
                        <TableCell className="whitespace-nowrap">
                          {formatDateTime(link.createdAt)}
                        </TableCell>
                        <TableCell>
                          {canManage && link.status !== 'ARCHIVED' ? (
                            <div className="flex flex-wrap items-center gap-2">
                              <Button
                                size="sm"
                                variant="outline"
                                onClick={() => setEditingId(editingId === link.id ? null : link.id)}
                              >
                                {editingId === link.id
                                  ? t('campaign.placements.collapseEdit')
                                  : t('campaign.common.edit')}
                              </Button>
                              {link.status === 'ACTIVE' ? (
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => void changeStatus(link, 'DISABLED')}
                                >
                                  {t('campaign.tl.disable')}
                                </Button>
                              ) : statusOptions(TRACKING_LINK_TRANSITIONS, link.status).includes(
                                  'ACTIVE',
                                ) ? (
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => void changeStatus(link, 'ACTIVE')}
                                >
                                  {t('campaign.tl.enable')}
                                </Button>
                              ) : null}
                              {!campaignArchived ? (
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => {
                                    setArchiveError(null);
                                    setArchiveTarget(link);
                                  }}
                                >
                                  {t('campaign.common.archive')}
                                </Button>
                              ) : null}
                            </div>
                          ) : (
                            <span className="text-xs text-muted-foreground">
                              {link.status === 'ARCHIVED'
                                ? t('campaign.common.archivedFinal')
                                : !canManage
                                  ? t('campaign.common.readOnlyShort')
                                  : t('campaign.common.campaignArchived')}
                            </span>
                          )}
                        </TableCell>
                      </TableRow>,
                    ];
                    if (editingId === link.id) {
                      rows.push(
                        <TrackingLinkEditRow
                          key={`${link.id}-edit`}
                          ws={ws}
                          link={link}
                          campaignArchived={campaignArchived}
                          onDone={() => setEditingId(null)}
                        />,
                      );
                    }
                    return rows;
                  })
                ) : (
                  <TableEmpty colSpan={6}>
                    <EmptyState
                      title={t('campaign.tl.emptyTitle')}
                      description={t('campaign.tl.emptyDesc')}
                      action={
                        canManage && !campaignArchived ? (
                          <Button
                            size="sm"
                            onClick={() => {
                              setCreated(null);
                              document.getElementById('tl-dest')?.focus();
                            }}
                          >
                            {t('campaign.tl.createTitle')}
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
        title={t('campaign.tl.archiveTitle')}
        description={t('campaign.tl.archiveDesc', { code: archiveTarget?.shortCode ?? '' })}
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
