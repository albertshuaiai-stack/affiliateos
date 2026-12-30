import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { createAdGroup, updateAdGroup, type AdGroup } from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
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
import { AD_GROUP_TRANSITIONS, statusOptions } from '@/features/campaigns/options';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useCampaignLayout } from './CampaignLayout';

function errorText(error: unknown, fallback: string): string {
  if (isApiError(error) && error.code === 'DATA_CONFLICT') {
    return '名称已存在于本 Campaign，请修改后重试';
  }
  return isApiError(error) ? error.message : fallback;
}

interface AdGroupRowProps {
  ws: string;
  adGroup: AdGroup;
  canManage: boolean;
  campaignArchived: boolean;
}

function AdGroupRow({ ws, adGroup, canManage, campaignArchived }: AdGroupRowProps) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [editing, setEditing] = useState(false);
  const [nameDraft, setNameDraft] = useState(adGroup.name);
  const [statusDraft, setStatusDraft] = useState(adGroup.status);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const options = statusOptions(AD_GROUP_TRANSITIONS, adGroup.status);
  const archived = adGroup.status === 'ARCHIVED';
  const nameId = `ag-name-${adGroup.id}`;
  const statusId = `ag-status-${adGroup.id}`;
  const changed = nameDraft.trim() !== adGroup.name || statusDraft !== adGroup.status;

  const startEdit = () => {
    setNameDraft(adGroup.name);
    setStatusDraft(adGroup.status);
    setError(null);
    setEditing(true);
  };

  const [confirmArchive, setConfirmArchive] = useState(false);

  const doSave = async () => {
    const trimmed = nameDraft.trim();
    setSaving(true);
    setError(null);
    try {
      await updateAdGroup(ws, adGroup.id, {
        name: trimmed,
        status: statusDraft !== adGroup.status ? statusDraft : undefined,
      });
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      toast.success('已保存。');
      setEditing(false);
      setConfirmArchive(false);
    } catch (caught) {
      setError(
        isApiError(caught) && caught.status === 409
          ? `${errorText(caught, '保存失败')}`
          : errorText(caught, '保存失败，请稍后重试'),
      );
      setConfirmArchive(false);
    } finally {
      setSaving(false);
    }
  };

  const save = async () => {
    const trimmed = nameDraft.trim();
    if (trimmed === '') {
      setError('请输入 Ad Group 名称');
      return;
    }
    if (trimmed.length > 160) {
      setError('Ad Group 名称最多 160 个字符');
      return;
    }
    // 归档属高影响动作（组件规范 §7.2）：先确认 + 勾选「我已了解后果」
    if (statusDraft === 'ARCHIVED' && adGroup.status !== 'ARCHIVED') {
      setConfirmArchive(true);
      return;
    }
    await doSave();
  };

  return (
    <>
      <TableRow>
        <TableCell>
          {editing ? (
            <div className="space-y-1">
              <Label htmlFor={nameId} className="text-xs">
                名称
              </Label>
              <Input
                id={nameId}
                maxLength={160}
                value={nameDraft}
                onChange={(event) => setNameDraft(event.target.value)}
              />
            </div>
          ) : (
            <span className="font-medium">{adGroup.name}</span>
          )}
        </TableCell>
        <TableCell>
          {editing ? (
            <div className="space-y-1">
              <Label htmlFor={statusId} className="text-xs">
                状态
              </Label>
              <Select
                id={statusId}
                className="h-8 w-36"
                value={statusDraft}
                onChange={(event) => setStatusDraft(event.target.value)}
              >
                <option value={adGroup.status}>{statusLabel(adGroup.status)}（当前）</option>
                {options.map((option) => (
                  <option key={option} value={option}>
                    {statusLabel(option)}
                  </option>
                ))}
              </Select>
              {adGroup.status === 'DRAFT' ? (
                <p className="text-xs text-muted-foreground">
                  草稿状态的 Ad Group 只能通过 Launch 成功后启用（不能直接切换）
                </p>
              ) : null}
            </div>
          ) : (
            <CampaignStatusBadge status={adGroup.status} />
          )}
        </TableCell>
        <TableCell className="whitespace-nowrap">{formatDateTime(adGroup.createdAt)}</TableCell>
        <TableCell className="whitespace-nowrap">{formatDateTime(adGroup.updatedAt)}</TableCell>
        <TableCell>
          {editing ? (
            <div className="space-y-1">
              <div className="flex gap-2">
                <Button size="sm" loading={saving} disabled={!changed} onClick={() => void save()}>
                  保存
                </Button>
                <Button
                  size="sm"
                  variant="outline"
                  disabled={saving}
                  onClick={() => {
                    setEditing(false);
                    setError(null);
                  }}
                >
                  取消
                </Button>
              </div>
              <FieldError id="error-error" message={error ?? undefined} />
            </div>
          ) : canManage && !archived && !campaignArchived ? (
            <div className="flex items-center gap-2">
              <Button size="sm" variant="outline" onClick={startEdit}>
                编辑
              </Button>
            </div>
          ) : archived ? (
            <span className="text-xs text-muted-foreground">已归档（不可恢复）</span>
          ) : !canManage ? (
            <span className="text-xs text-muted-foreground">只读</span>
          ) : (
            <span className="text-xs text-muted-foreground">Campaign 已归档</span>
          )}
        </TableCell>
      </TableRow>
      <ConfirmDialog
        open={confirmArchive}
        title="归档 Ad Group？"
        description={`${adGroup.name}：归档后不可恢复，也不会再出现在可用列表中；不会改动 Google Ads 侧。`}
        confirmLabel="归档"
        pending={saving}
        error={error}
        onCancel={() => {
          if (saving) return;
          setConfirmArchive(false);
        }}
        onConfirm={() => {
          void doSave();
        }}
      />
    </>
  );
}

/** Campaign → Ad Groups Tab（4.4）：列表/创建/改名/状态（ACTIVE↔PAUSED→ARCHIVED；DRAFT→ACTIVE 仅随 launch 激活）。 */
export function CampaignAdGroupsPage() {
  const { ws, campaign } = useCampaignLayout();
  const canManage = useCan('campaigns:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const [name, setName] = useState('');
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const campaignArchived = campaign.status === 'ARCHIVED';
  const adGroups = campaign.adGroups;

  const create = async () => {
    const trimmed = name.trim();
    if (trimmed === '') {
      setCreateError('请输入 Ad Group 名称');
      return;
    }
    if (trimmed.length > 160) {
      setCreateError('Ad Group 名称最多 160 个字符');
      return;
    }
    setCreating(true);
    setCreateError(null);
    try {
      await createAdGroup(ws, campaign.id, { name: trimmed });
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      setName('');
      toast.success('已创建 Ad Group。');
    } catch (error) {
      setCreateError(errorText(error, '创建 Ad Group 失败，请稍后重试'));
    } finally {
      setCreating(false);
    }
  };

  return (
    <div className="space-y-4">
      {canManage && !campaignArchived ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">新建 Ad Group</h2>
            </CardTitle>
            <p className="text-sm text-muted-foreground">
              名称在同一 Campaign 内唯一（重名会被拒绝）；新建为草稿状态，启用需等待 Launch 结果。
            </p>
          </CardHeader>
          <CardContent>
            <div className="flex flex-wrap items-end gap-3">
              <div className="space-y-1.5">
                <Label htmlFor="adgroup-new-name">新 Ad Group 名称</Label>
                <Input
                  id="adgroup-new-name"
                  className="w-72"
                  maxLength={160}
                  value={name}
                  onChange={(event) => setName(event.target.value)}
                />
              </div>
              <Button loading={creating} onClick={() => void create()}>
                创建 Ad Group
              </Button>
            </div>
            <FieldError id="createError-error" message={createError ?? undefined} />
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {campaignArchived
            ? 'Campaign 已归档：不能新建 Ad Group。'
            : '只读：你没有修改权限，不能新建/修改 Ad Group。'}
        </p>
      )}

      <TableWrapper>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>名称</TableHead>
              <TableHead>状态</TableHead>
              <TableHead>创建时间</TableHead>
              <TableHead>更新时间</TableHead>
              <TableHead>操作</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {adGroups.length > 0 ? (
              adGroups.map((adGroup) => (
                <AdGroupRow
                  key={adGroup.id}
                  ws={ws}
                  adGroup={adGroup}
                  canManage={canManage}
                  campaignArchived={campaignArchived}
                />
              ))
            ) : (
              <TableEmpty colSpan={5}>
                <EmptyState
                  title="还没有 Ad Group"
                  description="创建 Campaign 时会自动生成一个 Main；也可以在上方新建。"
                />
              </TableEmpty>
            )}
          </TableBody>
        </Table>
      </TableWrapper>
    </div>
  );
}
