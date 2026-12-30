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
      setError('请输入有效的邮箱地址（最多 320 个字符）。');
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
      toast.success('邀请已创建；邀请链接仅显示一次，请立即复制保存。');
    } catch (caught) {
      if (isApiError(caught) && caught.code === 'DATA_CONFLICT') {
        setError('该邮箱已是工作区成员，无需重复邀请。');
      } else {
        setError(isApiError(caught) ? caught.message : '创建邀请失败，请稍后重试');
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
            <h2 className="text-base font-semibold">创建邀请</h2>
          </CardTitle>
          <CardDescription>
            输入对方邮箱生成一次性邀请链接；对方使用该链接登录后即可接受邀请并加入工作区。邀请链接仅显示一次。
          </CardDescription>
        </CardHeader>
        <CardContent>
          <form
            onSubmit={(event) => void onSubmit(event)}
            className="flex flex-wrap items-end gap-3"
            noValidate
          >
            <div className="space-y-1.5">
              <Label htmlFor="invite-email">邮箱</Label>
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
              创建邀请
            </Button>
          </form>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">邀请记录</h2>
          </CardTitle>
        </CardHeader>
        <CardContent className="text-sm text-muted-foreground">
          邀请记录查询暂未开放（接口尚未提供）：当前可创建邀请；如需撤销未接受的邀请，请保留创建时返回的邀请信息并联系管理员处理。
        </CardContent>
      </Card>

      {revealed ? (
        <SecretRevealDialog
          title="邀请已创建：邀请链接仅显示一次"
          description={`邀请 ${revealed.email}；有效期至 ${formatDateTime(revealed.expiresAt)}。请把链接发给对方：对方登录后打开即可接受邀请。`}
          secret={revealed.link}
          warning="如链接丢失，请重新创建邀请（旧链接仍有效，直至过期或被使用）。"
          onClose={() => setRevealed(null)}
        />
      ) : null}
    </div>
  );
}
