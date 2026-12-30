import { Link, useParams } from 'react-router';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { useCan, useWorkspaceMe } from '@/features/workspace/workspace-context';
import { roleLabel, statusLabel } from '@/lib/statusLabels';

/** 设置：个人资料只读（改密/改资料 API 暂未开放）+ 当前工作区权限概览 + 集成与流量源入口。 */
export function SettingsPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const authMe = useAuthMe();
  const me = useWorkspaceMe();
  const canReadCampaigns = useCan('campaigns:read');
  const canManageCampaigns = useCan('campaigns:manage');
  const canManageTracking = useCan('tracking:manage');

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / 设置</p>
        <h1 className="text-xl font-semibold">设置</h1>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">个人资料</h2>
          </CardTitle>
          <CardDescription>只读展示（改密 / 改资料 API 暂未开放）</CardDescription>
        </CardHeader>
        <CardContent className="space-y-1 text-sm">
          <p>邮箱：{authMe.data?.email ?? '加载中…'}</p>
          <p>
            用户 ID：<span className="font-mono text-xs">{authMe.data?.userId ?? '—'}</span>
          </p>
          <p className="text-xs text-muted-foreground">
            修改密码、修改显示名称、邮箱验证状态查询：暂未开放。
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">当前工作区权限</h2>
          </CardTitle>
          <CardDescription>
            按你在当前工作区的权限显示（仅影响界面可见性；实际权限以后端校验为准）
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm">
          <p>
            工作区 ID：<span className="font-mono text-xs">{me.workspaceId}</span>
          </p>
          <p>
            成员状态：{statusLabel(me.membershipStatus)}；角色：
            {me.roleCodes.map(roleLabel).join('、') || '—'}
          </p>
          <p>
            可用权限：共 {me.permissions.length}{' '}
            项（左侧导航只显示你有权限的功能；实际权限以后端校验为准）。
          </p>
          <p className="text-xs text-muted-foreground">
            权限由工作区管理员分配；需要调整请联系管理员。
          </p>
        </CardContent>
      </Card>
      {canReadCampaigns ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">Campaign 资源</h2>
            </CardTitle>
            <CardDescription>
              流量源目录只读；流量源账号（创建 / 轮换密钥 /
              吊销，密钥一次性显示）需要管理权限；与「平台账号」是两类不同资源。
            </CardDescription>
          </CardHeader>
          <CardContent className="flex flex-wrap gap-4 text-sm">
            <Link
              to={`/w/${ws}/settings/integrations#traffic-sources`}
              className="text-primary underline-offset-4 hover:underline"
            >
              流量源（只读）
            </Link>
            {canManageCampaigns ? (
              <Link
                to={`/w/${ws}/settings/integrations#traffic-source-accounts`}
                className="text-primary underline-offset-4 hover:underline"
              >
                流量源账号（创建 / 轮换 token / 吊销）
              </Link>
            ) : (
              <span className="text-muted-foreground">
                流量源账号：需要管理权限（只读成员不可见）
              </span>
            )}
          </CardContent>
        </Card>
      ) : null}
      {canManageTracking ? (
        <Card>
          <CardHeader>
            <CardTitle>
              <h2 className="text-base font-semibold">Webhook 回调</h2>
            </CardTitle>
            <CardDescription>
              为联盟平台账号生成 / 轮换回调令牌（令牌仅显示一次）；吊销后该账号回调地址立即失效。
            </CardDescription>
          </CardHeader>
          <CardContent className="text-sm">
            <Link
              to={`/w/${ws}/settings/integrations#webhook-tokens`}
              className="text-primary underline-offset-4 hover:underline"
            >
              Webhook 令牌（回调地址）
            </Link>
          </CardContent>
        </Card>
      ) : null}
    </div>
  );
}
