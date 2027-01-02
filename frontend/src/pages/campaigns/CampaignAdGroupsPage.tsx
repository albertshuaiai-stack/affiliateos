import { useState } from 'react';
import { getCurrentLocale, tFor } from '@/i18n';
import { useI18n } from '@/i18n/useI18n';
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
    return tFor(getCurrentLocale(), 'campaign.common.nameConflict');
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
  const { t, locale } = useI18n();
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
      toast.success(t('affiliate.offer.saved'));
      setEditing(false);
      setConfirmArchive(false);
    } catch (caught) {
      setError(
        isApiError(caught) && caught.status === 409
          ? `${errorText(caught, t('campaign.common.saveFailedShort'))}`
          : errorText(caught, t('affiliate.common.saveFailed')),
      );
      setConfirmArchive(false);
    } finally {
      setSaving(false);
    }
  };

  const save = async () => {
    const trimmed = nameDraft.trim();
    if (trimmed === '') {
      setError(t('campaign.adGroups.errNameRequired'));
      return;
    }
    if (trimmed.length > 160) {
      setError(t('campaign.adGroups.errNameTooLong'));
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
                {t('affiliate.common.name')}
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
                {t('campaign.common.status')}
              </Label>
              <Select
                id={statusId}
                className="h-8 w-36"
                value={statusDraft}
                onChange={(event) => setStatusDraft(event.target.value)}
              >
                <option value={adGroup.status}>
                  {statusLabel(adGroup.status, locale)}
                  {t('campaign.common.currentSuffix')}
                </option>
                {options.map((option) => (
                  <option key={option} value={option}>
                    {statusLabel(option, locale)}
                  </option>
                ))}
              </Select>
              {adGroup.status === 'DRAFT' ? (
                <p className="text-xs text-muted-foreground">{t('campaign.adGroups.draftHint')}</p>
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
                  {t('affiliate.common.save')}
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
                  {t('affiliate.common.cancel')}
                </Button>
              </div>
              <FieldError id="error-error" message={error ?? undefined} />
            </div>
          ) : canManage && !archived && !campaignArchived ? (
            <div className="flex items-center gap-2">
              <Button size="sm" variant="outline" onClick={startEdit}>
                {t('campaign.common.edit')}
              </Button>
            </div>
          ) : archived ? (
            <span className="text-xs text-muted-foreground">
              {t('campaign.common.archivedFinal')}
            </span>
          ) : !canManage ? (
            <span className="text-xs text-muted-foreground">
              {t('campaign.common.readOnlyShort')}
            </span>
          ) : (
            <span className="text-xs text-muted-foreground">
              {t('campaign.common.campaignArchived')}
            </span>
          )}
        </TableCell>
      </TableRow>
      <ConfirmDialog
        open={confirmArchive}
        title={t('campaign.adGroups.archiveTitle')}
        description={t('campaign.adGroups.archiveDesc', { name: adGroup.name })}
        confirmLabel={t('campaign.common.archive')}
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
  const { t } = useI18n();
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
      setCreateError(t('campaign.adGroups.errNameRequired'));
      return;
    }
    if (trimmed.length > 160) {
      setCreateError(t('campaign.adGroups.errNameTooLong'));
      return;
    }
    setCreating(true);
    setCreateError(null);
    try {
      await createAdGroup(ws, campaign.id, { name: trimmed });
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      setName('');
      toast.success(t('campaign.adGroups.created'));
    } catch (error) {
      setCreateError(errorText(error, t('campaign.adGroups.createFailed')));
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
              <h2 className="text-base font-semibold">{t('campaign.adGroups.createTitle')}</h2>
            </CardTitle>
            <p className="text-sm text-muted-foreground">{t('campaign.adGroups.createDesc')}</p>
          </CardHeader>
          <CardContent>
            <div className="flex flex-wrap items-end gap-3">
              <div className="space-y-1.5">
                <Label htmlFor="adgroup-new-name">{t('campaign.adGroups.field.name')}</Label>
                <Input
                  id="adgroup-new-name"
                  className="w-72"
                  maxLength={160}
                  value={name}
                  onChange={(event) => setName(event.target.value)}
                />
              </div>
              <Button loading={creating} onClick={() => void create()}>
                {t('campaign.adGroups.submit')}
              </Button>
            </div>
            <FieldError id="createError-error" message={createError ?? undefined} />
          </CardContent>
        </Card>
      ) : (
        <p className="text-sm text-muted-foreground">
          {campaignArchived ? t('campaign.adGroups.archivedNote') : t('campaign.adGroups.readOnly')}
        </p>
      )}

      <TableWrapper>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>{t('affiliate.common.name')}</TableHead>
              <TableHead>{t('campaign.common.status')}</TableHead>
              <TableHead>{t('affiliate.common.createdAt')}</TableHead>
              <TableHead>{t('campaign.common.updatedAt')}</TableHead>
              <TableHead>{t('campaign.common.actions')}</TableHead>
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
                  title={t('campaign.adGroups.emptyTitle')}
                  description={t('campaign.adGroups.emptyDesc')}
                />
              </TableEmpty>
            )}
          </TableBody>
        </Table>
      </TableWrapper>
    </div>
  );
}
