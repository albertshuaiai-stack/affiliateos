import { Link, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listWorkspaces } from '@/api/workspaces';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { FirstRunChecklist } from '@/features/dashboard/FirstRunChecklist';
import { useCan, useWorkspaceMe } from '@/features/workspace/workspace-context';
import { queryKeys } from '@/lib/queryKeys';
import { roleLabel, statusLabel } from '@/lib/statusLabels';

/** 工作区首页：欢迎信息 + 「下一步可以做什么」入口（按权限显示）。 */
export function WorkspaceHomePage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const me = useWorkspaceMe();
  const authMe = useAuthMe();
  const canReadAffiliate = useCan('affiliate:read');
  const canReadCampaigns = useCan('campaigns:read');
  const canReadTracking = useCan('tracking:read');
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
          <CardDescription>AffiliateOS Web Console · 工作区概览</CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm leading-6 text-muted-foreground">
          <p>
            当前成员状态：{statusLabel(me.membershipStatus)}；角色：
            {me.roleCodes.map((code) => roleLabel(code)).join('、') || '—'}
          </p>
          <p>左侧导航按你的权限显示；没有权限的模块不会出现。</p>
          <p className="text-xs">界面只控制可见性，实际权限以后端校验为准。</p>
        </CardContent>
      </Card>
      <FirstRunChecklist />
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">下一步可以做什么</h2>
          </CardTitle>
          <CardDescription>常用入口（按你的权限显示）</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-wrap gap-x-6 gap-y-2 text-sm">
          {canReadAffiliate ? (
            <>
              <Link
                to={`/w/${ws}/affiliate/networks`}
                className="text-primary underline-offset-4 hover:underline"
              >
                查看平台目录
              </Link>
              <Link
                to={`/w/${ws}/affiliate/accounts`}
                className="text-primary underline-offset-4 hover:underline"
              >
                管理平台账号与凭证
              </Link>
              <Link
                to={`/w/${ws}/affiliate/offers`}
                className="text-primary underline-offset-4 hover:underline"
              >
                查看 Offers 与佣金规则
              </Link>
            </>
          ) : null}
          {canReadCampaigns ? (
            <Link
              to={`/w/${ws}/campaigns`}
              className="text-primary underline-offset-4 hover:underline"
            >
              进入 Campaign 列表
            </Link>
          ) : null}
          {canReadTracking ? (
            <Link
              to={`/w/${ws}/tracking`}
              className="text-primary underline-offset-4 hover:underline"
            >
              查看转化与追踪
            </Link>
          ) : null}
          <Link
            to={`/w/${ws}/settings`}
            className="text-primary underline-offset-4 hover:underline"
          >
            设置
          </Link>
        </CardContent>
      </Card>
    </div>
  );
}
