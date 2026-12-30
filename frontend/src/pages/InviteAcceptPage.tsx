import { useState } from 'react';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { authApi } from '@/api/auth';
import { acceptInvitation } from '@/api/members';
import { isApiError } from '@/api/problem';
import { useSession } from '@/app/useSession';
import { LoadingState } from '@/components/feedback/LoadingState';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { queryKeys } from '@/lib/queryKeys';
import { buildLoginPath } from '@/lib/navigation';

function inviteError(error: unknown): string {
  if (isApiError(error)) {
    if (error.status === 404 || error.code === 'WORKSPACE_MEMBER_INVITATION_NOT_AVAILABLE') {
      return '邀请链接无效或已过期，请联系工作区管理员重新邀请。';
    }
    if (error.status === 409) return '该邀请已被使用，或你已经是该工作区的成员。';
    if (error.status === 403) return '无法接受该邀请（无访问权限）。';
    return error.message || '接受邀请失败，请稍后重试';
  }
  return '接受邀请失败，请稍后重试';
}

/**
 * 接受邀请（`/invite/:token?ws=<workspaceId>`，匿名可访问）：
 * 未登录 → 先登录（带 next 回跳本页）；POST /members/invitations/accept → 成功后进工作区首页（URL 中的 token 不再保留）；
 * 邀请令牌一次性：失败按错误类型给中文提示。
 */
export function InviteAcceptPage() {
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
            <h1 className="text-lg font-semibold">邀请链接无效</h1>
          </CardTitle>
          <CardDescription>
            邀请链接缺少必要信息（工作区或令牌）；请向工作区管理员重新索取邀请链接。
          </CardDescription>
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
            <h1 className="text-lg font-semibold">接受邀请</h1>
          </CardTitle>
          <CardDescription>请先登录；登录后会自动回到本页，再点击接受邀请。</CardDescription>
        </CardHeader>
        <CardContent>
          <Link
            to={buildLoginPath(next)}
            className="text-sm text-primary underline-offset-4 hover:underline"
          >
            去登录
          </Link>
        </CardContent>
      </Card>
    );
  }

  if (authMe.isPending) return <LoadingState label="正在确认登录信息…" />;

  const accept = async () => {
    setPending(true);
    setError(null);
    try {
      await acceptInvitation(ws, token);
      toast.success('已加入工作区。');
      await queryClient.invalidateQueries({ queryKey: queryKeys.workspaces() });
      await queryClient.invalidateQueries({ queryKey: queryKeys.me(ws) });
      navigate(`/w/${ws}`, { replace: true });
    } catch (caught) {
      setError(inviteError(caught));
    } finally {
      setPending(false);
    }
  };

  const currentEmail = authMe.data?.email;

  return (
    <Card className="mx-auto max-w-lg">
      <CardHeader>
        <CardTitle>
          <h1 className="text-lg font-semibold">接受工作区邀请</h1>
        </CardTitle>
        <CardDescription>
          {currentEmail ? `当前登录账号：${currentEmail}。` : ''}
          接受后你将加入该工作区（角色由管理员在成员页设置）。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {currentEmail ? (
          <p className="text-sm text-muted-foreground">
            请确认邀请是发给这个邮箱的；如果不是，请退出后换正确的账号登录再打开本链接。
          </p>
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
            接受邀请
          </Button>
          <Link
            to="/choose-workspace"
            className="text-sm text-primary underline-offset-4 hover:underline"
          >
            返回工作区列表
          </Link>
        </div>
      </CardContent>
    </Card>
  );
}
