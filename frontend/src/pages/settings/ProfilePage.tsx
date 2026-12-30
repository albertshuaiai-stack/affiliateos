import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { useWorkspaceMe } from '@/features/workspace/workspace-context';
import { roleLabel, statusLabel } from '@/lib/statusLabels';

/**
 * 我的资料（`/settings/profile`；登录即可看本人）：
 * 只读：邮箱、用户 ID（技术信息）、成员状态/角色（中文）；改密/改显示名/邮箱验证状态「暂未开放」；
 * 权限码收进「我的权限」折叠（不再整页展示）。
 */
export function ProfilePage() {
  const authMe = useAuthMe();
  const me = useWorkspaceMe();

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">我的资料</h2>
          </CardTitle>
          <CardDescription>只读展示；改密 / 改显示名 / 邮箱验证状态查询暂未开放</CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm">
          <p>邮箱：{authMe.data?.email ?? '加载中…'}</p>
          <p>
            成员状态：{statusLabel(me.membershipStatus)}；角色：
            {me.roleCodes.map(roleLabel).join('、') || '—'}
          </p>
          <p className="text-xs text-muted-foreground">
            修改密码、修改显示名称、邮箱验证状态查询：暂未开放（需要时请联系工作区管理员）。
          </p>
          <details className="rounded border bg-muted/30 p-2 text-xs">
            <summary className="cursor-pointer text-muted-foreground">
              技术信息（我的权限 / ID）
            </summary>
            <div className="mt-2 space-y-1">
              <p>工作区 ID：{me.workspaceId}</p>
              <p>用户 ID：{authMe.data?.userId ?? '—'}</p>
              <p>
                可用权限：共 {me.permissions.length} 项
                <span className="ml-1 font-mono break-all text-muted-foreground">
                  {me.permissions.join(', ') || '—'}
                </span>
              </p>
            </div>
          </details>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">我所在的角色</h2>
          </CardTitle>
          <CardDescription>
            角色决定你能看到的模块与可执行的操作（实际权限以后端校验为准）
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-1 text-sm text-muted-foreground">
          <p>所有者：管理工作区、成员与角色、邀请、全部业务模块。</p>
          <p>管理员：协助管理成员与角色、邀请与业务模块（具体以管理员分配的权限为准）。</p>
          <p>成员：查看与操作被授权的业务模块；成员管理类操作不可用。</p>
        </CardContent>
      </Card>
    </div>
  );
}
