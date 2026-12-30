import { NavLink, Outlet } from 'react-router';
import { cn } from '@/lib/utils';

const TABS = [
  { to: 'conversions', label: '转化' },
  { to: 'reconciliation', label: '对账' },
  { to: 'sync', label: '同步与数据质量' },
];

/** Tracking 模块布局（4.6）：子导航 + Outlet；路由守卫 tracking:read（OWNER/ADMIN）。 */
export function TrackingLayout() {
  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / Tracking</p>
        <h1 className="text-xl font-semibold">Tracking</h1>
        <p className="text-sm text-muted-foreground">
          转化回传、归因与对账：查看入库转化与归因结果，核对每日花费与佣金数据。
        </p>
      </div>
      <nav aria-label="Tracking 子导航" className="flex flex-wrap gap-1 border-b">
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
