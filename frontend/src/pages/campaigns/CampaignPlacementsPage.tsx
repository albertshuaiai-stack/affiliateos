import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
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
    return '名称已存在于本 Campaign，请修改后重试';
  }
  return isApiError(error) ? error.message : fallback;
}

interface PlacementEditRowProps {
  ws: string;
  placement: Placement;
  onDone: () => void;
}

function PlacementEditRow({ ws, placement, onDone }: PlacementEditRowProps) {
  const queryClient = useQueryClient();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [statusDraft, setStatusDraft] = useState(placement.status);
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<PlacementUpdateValues>({
    resolver: zodResolver(placementUpdateSchema),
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
      setError(placementError(caught, '保存失败，请稍后重试'));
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
            <Label htmlFor={`pl-edit-name-${placement.id}`}>Placement 名称（编辑）</Label>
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
            <Label htmlFor={`pl-edit-ext-${placement.id}`}>外部 Placement ID（编辑）</Label>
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
            <Label htmlFor={`pl-edit-country-${placement.id}`}>Country（编辑）</Label>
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
            <Label htmlFor={`pl-edit-status-${placement.id}`}>状态（编辑）</Label>
            <Select
              id={`pl-edit-status-${placement.id}`}
              value={statusDraft}
              onChange={(event) => setStatusDraft(event.target.value)}
            >
              <option value={placement.status}>{statusLabel(placement.status)}（当前）</option>
              {options.map((option) => (
                <option key={option} value={option}>
                  {statusLabel(option)}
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
              保存
            </Button>
            <Button type="button" size="sm" variant="outline" onClick={onDone}>
              取消
            </Button>
          </div>
        </form>
      </TableCell>
    </TableRow>
  );
}

/** Campaign → Placements Tab（4.4）：列表/创建/编辑（名字同 campaign 唯一）/状态（ACTIVE↔PAUSED→ARCHIVED）/归档确认。 */
export function CampaignPlacementsPage() {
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
    resolver: zodResolver(placementCreateSchema),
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
      toast.success('已创建 Placement。');
    } catch (error) {
      setCreateError(placementError(error, '创建 Placement 失败，请稍后重试'));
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
      toast.success('已归档 Placement（不可恢复）。');
      setArchiveTarget(null);
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : '归档失败，请稍后重试');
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
              <h2 className="text-base font-semibold">新建 Placement</h2>
            </CardTitle>
            <p className="text-sm text-muted-foreground">
              名称在同一 Campaign 内唯一（重名会被拒绝）；仅可选启用中的流量源；类型可选 SEARCH /
              DISPLAY / SOCIAL / FEED / EMAIL / OTHER；新建后为启用中。
            </p>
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
                <Label htmlFor="pl-source">流量源</Label>
                <Select
                  id="pl-source"
                  aria-invalid={errors.sourceId ? true : undefined}
                  aria-describedby={errors.sourceId ? 'pl-source-error' : undefined}
                  {...register('sourceId')}
                >
                  <option value="">请选择启用中的流量源</option>
                  {activeSources.map((source) => (
                    <option key={source.id} value={source.id}>
                      {source.code} · {source.name}
                    </option>
                  ))}
                </Select>
                <FieldError id="pl-source-error" message={errors.sourceId?.message} />
              </div>
              <div className="space-y-1">
                <Label htmlFor="pl-name">Placement 名称</Label>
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
                <Label htmlFor="pl-type">Placement 类型</Label>
                <Select id="pl-type" {...register('placementType')}>
                  {PLACEMENT_TYPES.map((type) => (
                    <option key={type} value={type}>
                      {type}
                    </option>
                  ))}
                </Select>
              </div>
              <div className="space-y-1">
                <Label htmlFor="pl-ext">外部 Placement ID（可选）</Label>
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
                <Label htmlFor="pl-country">Country（可选）</Label>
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
                  创建 Placement
                </Button>
              </div>
            </form>
            <FieldError id="createError-error" message={createError ?? undefined} />
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {campaignArchived
            ? 'Campaign 已归档：不能新建 Placement。'
            : '只读：你没有修改权限，不能新建/修改 Placement。'}
        </p>
      )}

      {placementsQuery.isPending ? (
        <PageSkeleton label="正在加载 Placements…" />
      ) : placementsQuery.isError ? (
        <ErrorState
          message={
            isApiError(placementsQuery.error)
              ? placementsQuery.error.message
              : '加载 Placements 失败'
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
                  <TableHead>名称</TableHead>
                  <TableHead>来源</TableHead>
                  <TableHead>类型</TableHead>
                  <TableHead>外部 ID</TableHead>
                  <TableHead>Country</TableHead>
                  <TableHead>状态</TableHead>
                  <TableHead>更新时间</TableHead>
                  <TableHead>操作</TableHead>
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
                                {editingId === placement.id ? '收起编辑' : '编辑'}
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
                                  归档
                                </Button>
                              ) : null}
                            </div>
                          ) : (
                            <span className="text-xs text-muted-foreground">
                              {placement.status === 'ARCHIVED'
                                ? '已归档（不可恢复）'
                                : !canManage
                                  ? '只读'
                                  : 'Campaign 已归档'}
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
                      title="还没有 Placement"
                      description="可以按流量源与类型（搜索 / 展示 / 社交等）登记投放位置，创建 Tracking Link 时可关联。"
                      action={
                        canManage && !campaignArchived ? (
                          <Button
                            size="sm"
                            onClick={() => document.getElementById('pl-name')?.focus()}
                          >
                            新建 Placement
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
        title="归档 Placement？"
        description={`${archiveTarget?.name ?? ''}\n归档后不可恢复；历史 Tracking Link 仍引用该 Placement 记录。`}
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
