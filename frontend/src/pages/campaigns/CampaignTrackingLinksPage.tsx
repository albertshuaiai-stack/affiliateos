import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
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

function CopyButton({ text, label = '复制' }: { text: string; label?: string }) {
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
      toast.error('复制失败，请手动选择文本后按 Ctrl+C 复制。');
    }
  };
  return (
    <Button size="sm" variant="outline" onClick={() => void copy()}>
      {copied ? '已复制' : label}
    </Button>
  );
}

/** 创建成功后的短链展示（短链 fast-path：origin + shortPath = /api/v1/t/{shortCode}，仅 ACTIVE 时 302）。 */
function ShortLinkResult({ link }: { link: TrackingLink }) {
  const shortUrl = absoluteShortUrl(link.shortPath);
  return (
    <div
      role="status"
      className="space-y-2 rounded-md border border-success/30 bg-success/10 p-3 text-sm"
    >
      <p className="font-medium">Tracking Link 已创建（短码不可修改；仅启用中的链接可跳转）：</p>
      <div className="space-y-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground">shortPath：</span>
          <code className="font-mono text-xs break-all">{link.shortPath}</code>
          <CopyButton text={shortUrl} label="复制短链" />
          <a
            href={link.shortPath}
            target="_blank"
            rel="noopener noreferrer"
            title="在新窗口打开短链（验证跳转）"
            className="text-xs text-primary underline-offset-4 hover:underline"
          >
            打开短链（新窗口）
          </a>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground">短链 URL：</span>
          <code className="font-mono text-xs break-all">{shortUrl}</code>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs text-muted-foreground">finalUrl：</span>
          <code className="font-mono text-xs break-all">{link.finalUrl}</code>
          <CopyButton text={link.finalUrl} label="复制 finalUrl" />
        </div>
      </div>
      <p className="text-xs text-muted-foreground">
        短链由当前站点域名 + shortPath
        组成；仅「启用中」的链接会跳转，停用或归档后短链失效；当前版本不记录点击。
      </p>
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
  const queryClient = useQueryClient();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<TrackingLinkUpdateValues>({
    resolver: zodResolver(trackingLinkUpdateSchema),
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
      setError(isApiError(caught) ? caught.message : '保存失败，请稍后重试');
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
            <Label htmlFor={`tl-edit-dest-${link.id}`}>Destination URL（编辑）</Label>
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
              ['utmSource', 'utm_source（编辑）'],
              ['utmMedium', 'utm_medium（编辑）'],
              ['utmCampaign', 'utm_campaign（编辑）'],
              ['utmContent', 'utm_content（编辑）'],
              ['utmTerm', 'utm_term（编辑）'],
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
              保存
            </Button>
            <Button type="button" size="sm" variant="outline" onClick={onDone}>
              取消
            </Button>
            <span className="self-center text-xs text-muted-foreground">
              {campaignArchived
                ? 'Campaign 已归档：PUT 会返回 409'
                : 'shortCode / shortPath 不可修改；status 用行内按钮'}
            </span>
          </div>
        </form>
      </TableCell>
    </TableRow>
  );
}

/** Campaign → Tracking Links Tab（4.4；设计 §5.1 G/H）：创建/编辑/禁用/启用/归档 + 短链展示（fast-path）。 */
export function CampaignTrackingLinksPage() {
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
    resolver: zodResolver(trackingLinkCreateSchema),
    defaultValues: trackingLinkCreateDefaults,
  });

  const onSubmit = handleSubmit(async (values) => {
    if (!hostAllowed(values.destinationUrl, offer)) {
      setError('destinationUrl', {
        message: 'Destination URL 的 host 必须属于该 Offer 的 landing_url / tracking_url 域名',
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
      toast.success('Tracking Link 已创建。');
    } catch (error) {
      setCreateError(isApiError(error) ? error.message : '创建 Tracking Link 失败，请稍后重试');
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
      toast.success(`已更新状态（→ ${statusLabel(status)}）。`);
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.campaigns.trackingLinks(ws, campaign.id),
        });
      }
      setRowError(isApiError(error) ? error.message : '更新状态失败，请稍后重试');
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
      toast.success('已归档 Tracking Link（短链已失效，不可恢复）。');
      setArchiveTarget(null);
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : '归档失败，请稍后重试');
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
              <h2 className="text-base font-semibold">新建 Tracking Link</h2>
            </CardTitle>
            <p className="text-sm text-muted-foreground">
              目标地址需为 http(s)、最长 2048，域名需与 Offer 的落地页 / 追踪地址一致，且不能包含
              subid、sub2id、gclid、irclickid（由追踪模板自动附加）； UTM 参数各最长 200，仅限字母 /
              数字 / . _ ~ -（按固定顺序追加，不覆盖已有同名参数；建议不要带 #
              片段）。创建后生成短码与短链路径（不可修改）。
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
                  placeholder={offer ? `host 需为 ${offer.landingUrl} 等同域` : 'https://…'}
                  aria-invalid={errors.destinationUrl ? true : undefined}
                  aria-describedby={errors.destinationUrl ? 'tl-dest-error' : undefined}
                  {...register('destinationUrl')}
                />
                <FieldError id="tl-dest-error" message={errors.destinationUrl?.message} />
              </div>
              {(
                [
                  ['utmSource', 'utm_source（可选）'],
                  ['utmMedium', 'utm_medium（可选）'],
                  ['utmCampaign', 'utm_campaign（可选）'],
                  ['utmContent', 'utm_content（可选）'],
                  ['utmTerm', 'utm_term（可选）'],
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
                <Label htmlFor="tl-placement">Placement（可选，本 Campaign）</Label>
                <Select id="tl-placement" {...register('placementId')}>
                  <option value="">无</option>
                  {placements.map((placement) => (
                    <option key={placement.id} value={placement.id}>
                      {placement.name}（{placement.placementType}）
                    </option>
                  ))}
                </Select>
              </div>
              <div className="space-y-1">
                <Label htmlFor="tl-source">流量源（可选）</Label>
                <Select id="tl-source" {...register('trafficSourceId')}>
                  <option value="">无</option>
                  {sources.map((source) => (
                    <option key={source.id} value={source.id}>
                      {source.code} · {source.name}
                    </option>
                  ))}
                </Select>
              </div>
              <div className="sm:col-span-3">
                <Button type="submit" loading={creating}>
                  创建 Tracking Link
                </Button>
              </div>
            </form>
            <FieldError id="createError-error" message={createError ?? undefined} />
            {created ? <ShortLinkResult link={created} /> : null}
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {campaignArchived
            ? 'Campaign 已归档：不能新建 Tracking Link。'
            : '只读：你没有修改权限，不能新建/修改 Tracking Link。'}
        </p>
      )}

      {linksQuery.isPending ? (
        <PageSkeleton label="正在加载 Tracking Links…" />
      ) : linksQuery.isError ? (
        <ErrorState
          message={
            isApiError(linksQuery.error) ? linksQuery.error.message : '加载 Tracking Links 失败'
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
                  <TableHead>短链（shortCode / shortPath）</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>Destination / finalUrl</TableHead>
                  <TableHead>UTM</TableHead>
                  <TableHead>创建时间</TableHead>
                  <TableHead>操作</TableHead>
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
                              打开短链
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
                                {editingId === link.id ? '收起编辑' : '编辑'}
                              </Button>
                              {link.status === 'ACTIVE' ? (
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => void changeStatus(link, 'DISABLED')}
                                >
                                  禁用
                                </Button>
                              ) : statusOptions(TRACKING_LINK_TRANSITIONS, link.status).includes(
                                  'ACTIVE',
                                ) ? (
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => void changeStatus(link, 'ACTIVE')}
                                >
                                  启用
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
                                  归档
                                </Button>
                              ) : null}
                            </div>
                          ) : (
                            <span className="text-xs text-muted-foreground">
                              {link.status === 'ARCHIVED'
                                ? '已归档（不可恢复）'
                                : !canManage
                                  ? '只读'
                                  : 'Campaign 已归档'}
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
                      title="还没有 Tracking Link"
                      description="创建后会生成短链与跳转地址；仅启用中的链接会跳转，停用或归档后短链失效。"
                      action={
                        canManage && !campaignArchived ? (
                          <Button
                            size="sm"
                            onClick={() => {
                              setCreated(null);
                              document.getElementById('tl-dest')?.focus();
                            }}
                          >
                            新建 Tracking Link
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
        title="归档 Tracking Link？"
        description={`shortCode：${archiveTarget?.shortCode ?? ''}\n归档后不可恢复；该短链将失效；历史跳转地址保留在记录中。`}
        confirmLabel="归档"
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
