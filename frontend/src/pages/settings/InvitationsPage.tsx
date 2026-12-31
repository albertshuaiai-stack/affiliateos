import { useState, type FormEvent } from 'react';
import { useParams } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { createInvitation } from '@/api/members';
import { isApiError } from '@/api/problem';
import { SecretRevealDialog } from '@/components/feedback/SecretRevealDialog';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { useI18n } from '@/i18n/useI18n';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';

interface RevealedInvite {
  email: string;
  invitationId: string;
  link: string;
  expiresAt: string;
}

/**
 * 邀请（`/settings/invitations`；members:invite）：
 * 创建邀请（email → 201 token/expiresAt）→ SecretRevealDialog 一次性显示邀请链接；
 * 邀请列表/重发/撤销接口未就绪（G9：无列表接口）→ 不做假列表/假按钮，页面注明「邀请记录查询暂未开放」；
 * 对方用该链接登录后接受（`/invite/:token`）。
 */
export function InvitationsPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [email, setEmail] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [revealed, setRevealed] = useState<RevealedInvite | null>(null);

  const onSubmit = async (event: FormEvent) => {
    event.preventDefault();
    const trimmed = email.trim();
    if (trimmed === '' || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmed) || trimmed.length > 320) {
      setError(t('settings.invitations.errEmail'));
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      const created = await createInvitation(ws, trimmed);
      const origin = typeof window !== 'undefined' && window.location ? window.location.origin : '';
      const link = `${origin}/invite/${created.token}?ws=${encodeURIComponent(ws)}`;
      setRevealed({
        email: trimmed,
        invitationId: created.invitationId,
        link,
        expiresAt: created.expiresAt,
      });
      setEmail('');
      await queryClient.invalidateQueries({ queryKey: queryKeys.audit.all(ws) });
      toast.success(t('settings.invitations.created'));
    } catch (caught) {
      if (isApiError(caught) && caught.code === 'DATA_CONFLICT') {
        setError(t('settings.invitations.errMember'));
      } else {
        setError(isApiError(caught) ? caught.message : t('settings.invitations.errFailed'));
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('settings.invitations.title')}</h2>
          </CardTitle>
          <CardDescription>{t('settings.invitations.desc')}</CardDescription>
        </CardHeader>
        <CardContent>
          <form
            onSubmit={(event) => void onSubmit(event)}
            className="flex flex-wrap items-end gap-3"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="invite-email">{t('settings.invitations.email')}</Label>
              <Input
                id="invite-email"
                type="email"
                className="h-8 w-72"
                maxLength={320}
                placeholder="name@example.com"
                value={email}
                aria-invalid={error ? true : undefined}
                aria-describedby={error ? 'invite-email-error' : undefined}
                onChange={(event) => setEmail(event.target.value)}
              />
              {error ? (
                <p id="invite-email-error" role="alert" className="text-xs text-destructive">
                  {error}
                </p>
              ) : null}
            </div>
            <Button type="submit" size="sm" loading={submitting}>
              {t('settings.invitations.submit')}
            </Button>
          </form>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('settings.invitations.records')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent className="text-sm text-muted-foreground">
          {t('settings.invitations.recordsNote')}
        </CardContent>
      </Card>

      {revealed ? (
        <SecretRevealDialog
          title={t('settings.invitations.reveal.title')}
          description={t('settings.invitations.reveal.desc', {
            email: revealed.email,
            expiresAt: formatDateTime(revealed.expiresAt),
          })}
          secret={revealed.link}
          warning={t('settings.invitations.reveal.warning')}
          onClose={() => setRevealed(null)}
        />
      ) : null}
    </div>
  );
}
