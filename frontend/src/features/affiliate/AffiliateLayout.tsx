import { NavLink, Outlet, useParams } from 'react-router';
import { useI18n } from '@/i18n/useI18n';
import { cn } from '@/lib/utils';

const TABS = [
  { suffix: 'networks', labelKey: 'affiliate.networks.title' },
  { suffix: 'accounts', labelKey: 'affiliate.common.networkAccount' },
  { suffix: 'programs', label: 'Programs' },
  { suffix: 'offers', label: 'Offers' },
] as const;

/** 4.3 Affiliate 主子导航（平台目录 / 平台账号 / Programs / Offers）；权限门控在外层 RequirePermission(affiliate:read)。 */
export function AffiliateLayout() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();

  return (
    <div className="space-y-4">
      <nav aria-label={t('affiliate.navAria')} className="flex gap-1 border-b">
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
            {'labelKey' in tab ? t(tab.labelKey) : tab.label}
          </NavLink>
        ))}
      </nav>
      <Outlet />
    </div>
  );
}
