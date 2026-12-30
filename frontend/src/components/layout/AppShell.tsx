import { NavLink, Outlet, useParams } from 'react-router';
import { isRefreshStorageShared } from '@/api/session';
import { LogoutButton } from '@/features/auth/LogoutButton';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { usePermissions } from '@/features/workspace/workspace-context';
import { WorkspaceSwitcher } from '@/features/workspace/WorkspaceSwitcher';
import { env } from '@/lib/env';
import { cn } from '@/lib/utils';

interface NavItem {
  label: string;
  /** 相对 /w/:ws 的子路径（空串 = 工作区首页） */
  suffix: string;
  /** UI 门控权限码（来自 G1 permissions[]；无权限码的项对所有成员可见） */
  permission?: string;
}

const NAV_ITEMS: NavItem[] = [
  { label: '首页', suffix: '' },
  { label: 'Affiliate', suffix: 'affiliate', permission: 'affiliate:read' },
  { label: 'Campaigns', suffix: 'campaigns', permission: 'campaigns:read' },
  { label: 'Tracking', suffix: 'tracking', permission: 'tracking:read' },
  { label: 'Commission', suffix: 'commission', permission: 'commission:read' },
  { label: 'Analytics', suffix: 'analytics', permission: 'analytics:read' },
  { label: '设置', suffix: 'settings' },
];

/**
 * 应用外壳（F1）：顶栏（工作区切换器 / 用户 / 退出登录）+ 按权限渲染的左侧导航 + 内容区。
 * 导航按 G1 permissions[] 过滤（不维护角色→权限映射）；无权限路由由 RequirePermission 渲染 403。
 */
export function AppShell() {
  const { ws = '' } = useParams<{ ws: string }>();
  const permissions = usePermissions();
  const authMe = useAuthMe();
  const visibleItems = NAV_ITEMS.filter(
    (item) => !item.permission || permissions.includes(item.permission),
  );
  const multiTabEnabled = isRefreshStorageShared();

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:top-2 focus:left-2 focus:z-50 focus:rounded-md focus:bg-primary focus:px-3 focus:py-2 focus:text-sm focus:text-primary-foreground"
      >
        跳到主要内容
      </a>
      <header className="flex h-14 shrink-0 items-center gap-4 border-b bg-card px-6">
        <span className="text-base font-semibold">{env.appName}</span>
        <WorkspaceSwitcher currentWorkspaceId={ws} />
        <div className="ml-auto flex items-center gap-3 text-sm">
          {authMe.data ? (
            <span className="text-muted-foreground" title={authMe.data.userId}>
              {authMe.data.email}
            </span>
          ) : null}
          <LogoutButton />
        </div>
      </header>
      {!multiTabEnabled ? (
        <div
          role="status"
          className="border-b border-warning/40 bg-warning/10 px-6 py-2 text-xs text-foreground"
        >
          多标签页会话未启用：当前浏览器无法共享登录状态，新标签页需要重新登录。
        </div>
      ) : null}
      <div className="flex min-h-0 flex-1">
        <aside className="w-[220px] shrink-0 border-r bg-card p-4">
          <nav aria-label="主导航">
            <ul className="space-y-1">
              {visibleItems.map((item) => (
                <li key={item.label}>
                  <NavLink
                    to={item.suffix === '' ? `/w/${ws}` : `/w/${ws}/${item.suffix}`}
                    end={item.suffix === ''}
                    className={({ isActive }) =>
                      cn(
                        'block rounded-md px-3 py-2 text-sm transition-colors',
                        isActive
                          ? 'bg-accent font-medium text-accent-foreground'
                          : 'text-muted-foreground hover:bg-accent/60 hover:text-foreground',
                      )
                    }
                  >
                    {item.label}
                  </NavLink>
                </li>
              ))}
            </ul>
          </nav>
          <p className="mt-4 px-3 text-xs leading-5 text-muted-foreground">
            导航按权限上下文（G1）渲染；业务页面在 F2–F5 接入。
          </p>
        </aside>
        <main id="main-content" className="min-w-0 flex-1 p-6">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
