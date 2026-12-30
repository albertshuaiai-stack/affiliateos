import { NavLink, Outlet } from 'react-router';
import { cn } from '@/lib/utils';

const TABS = [
  { to: 'transactions', label: '分录' },
  { to: 'facts', label: '事实' },
  { to: 'settlements', label: '结算单' },
  { to: 'adjustments', label: '调整' },
  { to: 'as-of', label: '截至报表' },
  { to: 'reconciliations', label: '对账' },
];

/**
 * Commission 模块布局（4.7；仅只读骨架/占位）：子导航 + Outlet；路由守卫 commission:read（OWNER/ADMIN）。
 * 页面在 4.7 接口就绪后替换占位；as-of 页面在报表口径确认（R3-02）前保持禁用态。
 */
export function CommissionLayout() {
  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">工作区 / Commission</p>
        <h1 className="text-xl font-semibold">Commission</h1>
        <p className="text-sm text-muted-foreground">
          佣金分录、结算、调整与截至报表；各页面在数据接口就绪后开放（当前为只读占位）。
        </p>
      </div>
      <nav aria-label="Commission 子导航" className="flex flex-wrap gap-1 border-b">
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
