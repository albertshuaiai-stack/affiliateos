import { useState } from 'react';
import { useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listNetworkAccounts } from '@/api/affiliate';
import { createOrRotateWebhookToken, revokeWebhookToken } from '@/api/tracking';
import { isApiError } from '@/api/problem';
import { SecretRevealDialog } from '@/components/feedback/SecretRevealDialog';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { Select } from '@/components/ui/select';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import { queryKeys } from '@/lib/queryKeys';

interface RevealedToken {
  accountName: string;
  token: string;
  url: string;
}

/**
 * Webhook 令牌（4.6.4；`/settings/integrations#webhook-tokens`）：
 * 每个联盟平台账号一个回调令牌；创建/轮换时原始令牌只显示一次（SecretRevealDialog），旧令牌立即失效；吊销不可恢复。
 * 无查询当前令牌/状态的接口 → 页面不展示「当前令牌」，仅提供操作与提示。
 */
export function WebhookTokensSection() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const canManage = useCan('tracking:manage');
  const toast = useToast();
  const [accountId, setAccountId] = useState('');
  const [pendingAction, setPendingAction] = useState<'rotate' | 'revoke' | null>(null);
  const [pending, setPending] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [revealed, setRevealed] = useState<RevealedToken | null>(null);

  const accountsQuery = useQuery({
    queryKey: queryKeys.affiliate.networkAccounts(ws, { page: 0, size: 100, webhookPicker: true }),
    queryFn: () => listNetworkAccounts(ws, { page: 0, size: 100 }),
    enabled: ws.length > 0 && canManage,
    staleTime: 60_000,
  });
  const accounts = accountsQuery.data?.items ?? [];
  const selectedId = accountId || accounts[0]?.id || '';
  const selected = accounts.find((account) => account.id === selectedId) ?? null;

  const runRotate = async () => {
    if (!selected) return;
    setPending(true);
    setActionError(null);
    try {
      const view = await createOrRotateWebhookToken(ws, selected.id);
      const origin = typeof window !== 'undefined' && window.location ? window.location.origin : '';
      setRevealed({
        accountName: t('webhook.accountLabel', {
          label: selected.label,
          code: selected.networkCode,
        }),
        token: view.token,
        url: `${origin}${view.webhookPath}`,
      });
      setPendingAction(null);
      toast.success(t('webhook.toast.generated'));
    } catch (error) {
      setActionError(isApiError(error) ? error.message : t('webhook.err.generate'));
    } finally {
      setPending(false);
    }
  };

  const runRevoke = async () => {
    if (!selected) return;
    setPending(true);
    setActionError(null);
    try {
      await revokeWebhookToken(ws, selected.id);
      setPendingAction(null);
      toast.success(t('webhook.toast.revoked'));
    } catch (error) {
      setActionError(isApiError(error) ? error.message : t('webhook.err.revoke'));
    } finally {
      setPending(false);
    }
  };

  if (!canManage) {
    return <p className="text-sm text-muted-foreground">{t('webhook.noPerm')}</p>;
  }

  return (
    <div className="space-y-3">
      <div>
        <h2 className="text-base font-semibold">{t('webhook.title')}</h2>
        <p className="text-sm text-muted-foreground">{t('webhook.desc')}</p>
      </div>
      {accountsQuery.isPending ? (
        <p className="text-sm text-muted-foreground">{t('webhook.loading')}</p>
      ) : accounts.length === 0 ? (
        <p className="text-sm text-muted-foreground">{t('webhook.noAccounts')}</p>
      ) : (
        <div className="flex flex-wrap items-end gap-3">
          <label className="flex flex-col gap-1">
            <span className="text-xs text-muted-foreground">{t('webhook.account')}</span>
            <Select
              aria-label={t('webhook.account')}
              className="h-8 w-64"
              value={selectedId}
              onChange={(event) => setAccountId(event.target.value)}
            >
              {accounts.map((account) => (
                <option key={account.id} value={account.id}>
                  {t('webhook.accountLabel', { label: account.label, code: account.networkCode })}
                </option>
              ))}
            </Select>
          </label>
          <Button
            size="sm"
            onClick={() => {
              setActionError(null);
              setPendingAction('rotate');
            }}
          >
            {t('webhook.create')}
          </Button>
          <Button
            size="sm"
            variant="outline"
            onClick={() => {
              setActionError(null);
              setPendingAction('revoke');
            }}
          >
            {t('webhook.revoke')}
          </Button>
        </div>
      )}

      <ConfirmDialog
        open={pendingAction === 'rotate' && selected !== null}
        title={t('webhook.rotate.title')}
        description={t('webhook.rotate.desc', {
          name: selected?.label ?? '',
          externalId: selected?.externalAccountId ?? '—',
        })}
        confirmLabel={t('webhook.rotate.confirmLabel')}
        acknowledge
        pending={pending}
        error={actionError}
        onCancel={() => {
          if (pending) return;
          setPendingAction(null);
          setActionError(null);
        }}
        onConfirm={() => {
          void runRotate();
        }}
      />
      <ConfirmDialog
        open={pendingAction === 'revoke' && selected !== null}
        title={t('webhook.revoke.title')}
        description={t('webhook.revoke.desc', {
          name: selected?.label ?? '',
          externalId: selected?.externalAccountId ?? '—',
        })}
        confirmLabel={t('webhook.revoke.confirmLabel')}
        acknowledge
        pending={pending}
        error={actionError}
        onCancel={() => {
          if (pending) return;
          setPendingAction(null);
          setActionError(null);
        }}
        onConfirm={() => {
          void runRevoke();
        }}
      />

      {revealed ? (
        <SecretRevealDialog
          title={t('webhook.reveal.title')}
          description={t('webhook.reveal.desc', { accountName: revealed.accountName })}
          secret={revealed.token}
          warning={t('webhook.reveal.warning', { url: revealed.url })}
          onClose={() => setRevealed(null)}
        />
      ) : null}
    </div>
  );
}
