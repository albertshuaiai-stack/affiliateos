import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { useWorkspaceMe } from '@/features/workspace/workspace-context';

/** 设置（F1 只读占位）：个人资料只读（改密/改资料 API 暂未开放）+ 当前工作区权限上下文（G1）。 */
export function SettingsPage() {
  const authMe = useAuthMe();
  const me = useWorkspaceMe();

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
            来自 G1 权限上下文（GET /workspaces/&#123;ws&#125;/me；只是 UI 门控，后端为最终授权者）
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm">
          <p>
            工作区 ID：<span className="font-mono text-xs">{me.workspaceId}</span>
          </p>
          <p>
            成员状态：{me.membershipStatus}；角色：{me.roleCodes.join('、') || '—'}
          </p>
          <p>
            权限码（{me.permissions.length}）：
            <span className="font-mono text-xs">{me.permissions.join(', ') || '—'}</span>
          </p>
        </CardContent>
      </Card>
    </div>
  );
}
