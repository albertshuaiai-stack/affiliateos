import { useState } from 'react';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { authApi } from '@/api/auth';
import { acceptInvitation } from '@/api/members';
import { isApiError } from '@/api/problem';
import { useSession } from '@/app/useSession';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import type { MessageKey } from '@/i18n';
import { queryKeys } from '@/lib/queryKeys';
import { buildLoginPath } from '@/lib/navigation';

type TFn = (key: MessageKey, params?: Record<string, string | number>) => string;

function inviteError(error: unknown, t: TFn): string {
  if (isApiError(error)) {
    if (error.status === 404 || error.code === 'WORKSPACE_MEMBER_INVITATION_NOT_AVAILABLE') {
      return t('invite.errInvalid');
    }
    if (error.status === 409) return t('invite.errUsed');
    if (error.status === 403) return t('invite.errForbidden');
    return error.message || t('invite.errFailed');
  }
  return t('invite.errFailed');
}

/**
 * 接受邀请（`/invite/:token?ws=<workspaceId>`，匿名可访问）：
 * 未登录 → 先登录（带 next 回跳本页）；POST /members/invitations/accept → 成功后进工作区首页（URL 中的 token 不再保留）；
 * 邀请令牌一次性：失败按错误类型给当前语言提示。
 */
export function InviteAcceptPage() {
  const { t } = useI18n();
  useDocumentTitle('invite.needLoginTitle');
  const { token = '' } = useParams<{ token: string }>();
  const [searchParams] = useSearchParams();
  const ws = searchParams.get('ws') ?? '';
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const session = useSession();
  const toast = useToast();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const authMe = useQuery({
    queryKey: queryKeys.authMe(),
    queryFn: () => authApi.me(),
    enabled: Boolean(session.accessToken),
    staleTime: 5 * 60_000,
  });

  if (ws === '' || token === '') {
    return (
      <Card>
        <CardHeader>
          <CardTitle>
            <h1 className="text-lg font-semibold">{t('invite.invalidTitle')}</h1>
          </CardTitle>
          <CardDescription>{t('invite.invalidDesc')}</CardDescription>
        </CardHeader>
      </Card>
    );
  }

  if (!session.accessToken) {
    const next = location.pathname + location.search;
    return (
      <Card>
        <CardHeader>
          <CardTitle>
            <h1 className="text-lg font-semibold">{t('invite.needLoginTitle')}</h1>
          </CardTitle>
          <CardDescription>{t('invite.needLoginDesc')}</CardDescription>
        </CardHeader>
        <CardContent>
          <Link
            to={buildLoginPath(next)}
            className="text-sm text-primary underline-offset-4 hover:underline"
          >
            {t('auth.verify.goLogin')}
          </Link>
        </CardContent>
      </Card>
    );
  }

  if (authMe.isPending) return <PageSkeleton label={t('invite.loading')} />;

  const accept = async () => {
    setPending(true);
    setError(null);
    try {
      await acceptInvitation(ws, token);
      toast.success(t('invite.joined'));
      await queryClient.invalidateQueries({ queryKey: queryKeys.workspaces() });
      await queryClient.invalidateQueries({ queryKey: queryKeys.me(ws) });
      navigate(`/w/${ws}`, { replace: true });
    } catch (caught) {
      setError(inviteError(caught, t));
    } finally {
      setPending(false);
    }
  };

  const currentEmail = authMe.data?.email;

  return (
    <Card className="mx-auto max-w-lg">
      <CardHeader>
        <CardTitle>
          <h1 className="text-lg font-semibold">{t('invite.acceptTitle')}</h1>
        </CardTitle>
        <CardDescription>
          {currentEmail ? t('invite.currentAccount', { email: currentEmail }) : ''}
          {t('invite.acceptDesc')}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {currentEmail ? (
          <p className="text-sm text-muted-foreground">{t('invite.confirmEmail')}</p>
        ) : null}
        {error ? (
          <p
            role="alert"
            className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            {error}
          </p>
        ) : null}
        <div className="flex flex-wrap items-center gap-3">
          <Button loading={pending} onClick={() => void accept()}>
            {t('invite.accept')}
          </Button>
          <Link
            to="/choose-workspace"
            className="text-sm text-primary underline-offset-4 hover:underline"
          >
            {t('invite.backList')}
          </Link>
        </div>
      </CardContent>
    </Card>
  );
}
