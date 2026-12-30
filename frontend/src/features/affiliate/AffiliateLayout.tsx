import { NavLink, Outlet, useParams } from 'react-router';
import { cn } from '@/lib/utils';

const TABS = [
  { suffix: 'networks', label: '平台目录' },
  { suffix: 'accounts', label: '平台账号' },
  { suffix: 'programs', label: 'Programs' },
  { suffix: 'offers', label: 'Offers' },
] as const;

/** 4.3 Affiliate 主子导航（平台目录 / 平台账号 / Programs / Offers）；权限门控在外层 RequirePermission(affiliate:read)。 */
export function AffiliateLayout() {
  const { ws = '' } = useParams<{ ws: string }>();

  return (
    <div className="space-y-4">
      <nav aria-label="Affiliate 子导航" className="flex gap-1 border-b">
        {TABS.map((tab) => (
          <NavLink
            key={tab.suffix}
            to={`/w/${ws}/affiliate/${tab.suffix}`}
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
