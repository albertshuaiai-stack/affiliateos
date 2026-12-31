import { NavLink, Outlet } from 'react-router';
import { useCan } from '@/features/workspace/workspace-context';
import { cn } from '@/lib/utils';

const TABS = [
  { to: 'overview', label: '概览', permission: undefined },
  { to: 'performance', label: '表现', permission: undefined },
  { to: 'revenue', label: '收入', permission: undefined },
  { to: 'anomalies', label: '异常', permission: undefined },
  { to: 'exports', label: '导出', permission: 'analytics:export' },
] as const;

/**
 * Analytics 模块布局（4.10）：子导航 + Outlet；路由守卫 analytics:read（OWNER/ADMIN）；导出需 analytics:export。
 * 收入（R3-05 利润口径）/ 异常（4.10.5 未接入）仍为占位/门禁态；概览/表现/导出已接 4.10.4/4.10.6。
 */
export function AnalyticsLayout() {
  const canExport = useCan('analytics:export');
  const tabs = TABS.filter((tab) => !tab.permission || canExport);

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / Analytics</p>
        <h1 className="text-xl font-semibold">Analytics</h1>
        <p className="text-sm text-muted-foreground">
          数据看板、表现、收入、异常与导出；收入/异常在与口径确认后开放。
        </p>
      </div>
      <nav aria-label="Analytics 子导航" className="flex flex-wrap gap-1 border-b">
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
