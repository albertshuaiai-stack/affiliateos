import { NavLink, Outlet } from 'react-router';
import { useCan } from '@/features/workspace/workspace-context';
import { cn } from '@/lib/utils';

/**
 * 设置模块布局（小舍设置页 IA 对齐稿 v1）：`/w/:ws/settings/*` 六个可见分区（通知设置 Phase B 不显示入口）。
 * 子导航按权限过滤；直达无权限路由由 router 的 RequirePermission 渲染 403 页。
 * 入口 `/settings` → 重定向 `/settings/profile`（router 层）。
 */
export function SettingsLayout() {
  const canMembersRead = useCan('members:read');
  const canMembersInvite = useCan('members:invite');
  const canWorkspaceRead = useCan('workspace:read');
  const canAuditRead = useCan('audit:read');
  const canCampaignsRead = useCan('campaigns:read');

  const tabs = [
    { to: 'profile', label: '我的资料', visible: true },
    { to: 'members', label: '成员与角色', visible: canMembersRead },
    { to: 'invitations', label: '邀请', visible: canMembersInvite },
    { to: 'workspace', label: '工作区', visible: canWorkspaceRead },
    { to: 'audit', label: '审计日志', visible: canAuditRead },
    { to: 'integrations', label: '集成与流量源', visible: canCampaignsRead },
  ].filter((tab) => tab.visible);

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / 设置</p>
        <h1 className="text-xl font-semibold">设置</h1>
        <p className="text-sm text-muted-foreground">
          个人资料、成员与角色、邀请、工作区信息、审计日志与集成配置；只显示你有权限查看的分区。
        </p>
      </div>
      <nav aria-label="设置子导航" className="flex flex-wrap gap-1 border-b">
        {tabs.map((tab) => (
          <NavLink
            key={tab.to}
            to={tab.to}
            className={({ isActive }) =>
              cn(
                '-mb-px border-b-2 px-3 py-2 text-sm transition-colors',
                isActive
                  ? 'border-primary font-medium text-primary'
                  : 'border-transparent text-muted-foreground hover:text-foreground',
              )
            }
          >
            {tab.label}
          </NavLink>
        ))}
      </nav>
      <Outlet />
    </div>
  );
}
