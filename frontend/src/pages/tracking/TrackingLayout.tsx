import { NavLink, Outlet } from 'react-router';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import type { MessageKey } from '@/i18n';
import { cn } from '@/lib/utils';

const TABS: { to: string; labelKey: MessageKey }[] = [
  { to: 'conversions', labelKey: 'tracking.tab.conversions' },
  { to: 'reconciliation', labelKey: 'tracking.tab.reconciliation' },
  { to: 'sync', labelKey: 'tracking.tab.sync' },
];

/** Tracking 模块布局（4.6）：子导航 + Outlet；路由守卫 tracking:read（OWNER/ADMIN）。 */
export function TrackingLayout() {
  const { t } = useI18n();
  useDocumentTitle('nav.tracking');
  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">{t('tracking.breadcrumb')}</p>
        <h1 className="text-xl font-semibold">Tracking</h1>
        <p className="text-sm text-muted-foreground">{t('tracking.desc')}</p>
      </div>
      <nav aria-label={t('tracking.navAria')} className="flex flex-wrap gap-1 border-b">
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
            {t(tab.labelKey)}
          </NavLink>
        ))}
      </nav>
      <Outlet />
    </div>
  );
}
