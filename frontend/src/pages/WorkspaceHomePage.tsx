import { useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listWorkspaces } from '@/api/workspaces';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { useWorkspaceMe } from '@/features/workspace/workspace-context';
import { queryKeys } from '@/lib/queryKeys';

/** 工作区首页（F1 外壳）：展示当前工作区 / 成员角色（来自 G1）；业务页面 F2–F5 接入。 */
export function WorkspaceHomePage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const me = useWorkspaceMe();
  const authMe = useAuthMe();
  const workspacesQuery = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });
  const workspace = workspacesQuery.data?.find((item) => item.id === ws);

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / 首页</p>
        <h1 className="text-xl font-semibold">{workspace?.name ?? ws}</h1>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">
              欢迎回来{authMe.data?.email ? `，${authMe.data.email}` : ''}
            </h2>
          </CardTitle>
          <CardDescription>AffiliateOS Web Console · F1 认证与应用外壳已就绪</CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm leading-6 text-muted-foreground">
          <p>
            当前成员状态：{me.membershipStatus}；角色：{me.roleCodes.join('、') || '—'}
          </p>
          <p>
            导航按你的权限码（G1 权限上下文）显示；业务模块（Affiliate / Campaigns / Tracking /
            Commission / Analytics）将在 F2–F5 接入。
          </p>
          <p className="text-xs">前端权限仅控制界面可见性；后端始终是最终授权者。</p>
        </CardContent>
      </Card>
    </div>
  );
}
