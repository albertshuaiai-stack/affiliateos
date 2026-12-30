import { NavLink, Outlet } from 'react-router';
import { cn } from '@/lib/utils';

const TABS = [
  { to: 'overview', label: '概览' },
  { to: 'performance', label: '表现' },
  { to: 'revenue', label: '收入' },
  { to: 'anomalies', label: '异常' },
  { to: 'exports', label: '导出' },
];

/**
 * Analytics 模块布局（4.10；仅只读骨架/占位）：子导航 + Outlet；路由守卫 analytics:read（OWNER/ADMIN）。
 * 数据接口就绪后替换占位；收入/利润相关页面在利润披露口径确认（R3-05）前保持禁用态。
 */
export function AnalyticsLayout() {
  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / Analytics</p>
        <h1 className="text-xl font-semibold">Analytics</h1>
        <p className="text-sm text-muted-foreground">
          数据看板、表现、收入、异常与导出；各页面在数据接口就绪后开放（当前为只读占位）。
        </p>
      </div>
      <nav aria-label="Analytics 子导航" className="flex flex-wrap gap-1 border-b">
        {TABS.map((tab) => (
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
