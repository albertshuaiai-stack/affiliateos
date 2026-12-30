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
import { queryKeys } from '@/lib/queryKeys';

interface RevealedToken {
  title: string;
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
        title: 'Webhook 令牌已生成（仅显示一次）',
        accountName: `${selected.label}（${selected.networkCode}）`,
        token: view.token,
        url: `${origin}${view.webhookPath}`,
      });
      setPendingAction(null);
      toast.success('令牌已生成（旧令牌立即失效）；请立即保存新令牌与回调地址。');
    } catch (error) {
      setActionError(isApiError(error) ? error.message : '生成令牌失败，请稍后重试');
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
      toast.success('已吊销令牌（该账号回调地址立即失效）。');
    } catch (error) {
      setActionError(isApiError(error) ? error.message : '吊销令牌失败，请稍后重试');
    } finally {
      setPending(false);
    }
  };

  if (!canManage) {
    return (
      <p className="text-sm text-muted-foreground">
        Webhook 令牌仅对有管理权限的管理员开放（需要 tracking:manage 权限）。
      </p>
    );
  }

  return (
    <div className="space-y-3">
      <div>
        <h2 className="text-base font-semibold">Webhook 令牌（回调地址）</h2>
        <p className="text-sm text-muted-foreground">
          每个联盟平台账号对应一个回调令牌。令牌只在创建或轮换时显示一次，关闭后不可再查看；如在联盟后台丢失，请重新轮换。
        </p>
      </div>
      {accountsQuery.isPending ? (
        <p className="text-sm text-muted-foreground">正在加载平台账号…</p>
      ) : accounts.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          还没有联盟平台账号；请先在 Affiliate → 平台账号创建账号，再回来生成回调令牌。
        </p>
      ) : (
        <div className="flex flex-wrap items-end gap-3">
          <label className="flex flex-col gap-1">
            <span className="text-xs text-muted-foreground">平台账号</span>
            <Select
              aria-label="平台账号"
              className="h-8 w-64"
              value={selectedId}
              onChange={(event) => setAccountId(event.target.value)}
            >
              {accounts.map((account) => (
                <option key={account.id} value={account.id}>
                  {account.label}（{account.networkCode}）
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
            创建 / 轮换令牌
          </Button>
          <Button
            size="sm"
            variant="outline"
            onClick={() => {
              setActionError(null);
              setPendingAction('revoke');
            }}
          >
            吊销令牌
          </Button>
        </div>
      )}

      <ConfirmDialog
        open={pendingAction === 'rotate' && selected !== null}
        title="创建 / 轮换 Webhook 令牌？"
        description={`${selected?.label ?? ''}（${selected?.externalAccountId ?? '—'}）\n将生成新令牌并立即替换旧令牌（旧令牌立即失效，联盟后台的回调地址需要更新）；新令牌仅显示一次。`}
        confirmLabel="生成令牌"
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
        title="吊销 Webhook 令牌？"
        description={`${selected?.label ?? ''}（${selected?.externalAccountId ?? '—'}）\n吊销后该账号的回调地址立即失效（回传将被拒绝）；不可恢复。`}
        confirmLabel="吊销令牌"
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
          title={revealed.title}
          description={`${revealed.accountName}：新令牌仅显示一次；旧令牌已失效。`}
          secret={revealed.token}
          warning={`回调地址（需复制到联盟后台）：${revealed.url}`}
          onClose={() => setRevealed(null)}
        />
      ) : null}
    </div>
  );
}
