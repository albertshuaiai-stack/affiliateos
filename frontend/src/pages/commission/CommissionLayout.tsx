import { NavLink, Outlet } from 'react-router';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import type { MessageKey } from '@/i18n';
import { cn } from '@/lib/utils';

const TABS: { to: string; labelKey: MessageKey }[] = [
  { to: 'transactions', labelKey: 'commission.tab.transactions' },
  { to: 'facts', labelKey: 'commission.tab.facts' },
  { to: 'settlements', labelKey: 'commission.tab.settlements' },
  { to: 'adjustments', labelKey: 'commission.tab.adjustments' },
  { to: 'as-of', labelKey: 'commission.tab.asOf' },
  { to: 'reconciliations', labelKey: 'commission.tab.reconciliations' },
];

/**
 * Commission 模块布局（4.7；仅只读骨架/占位）：子导航 + Outlet；路由守卫 commission:read（OWNER/ADMIN）。
 * 页面在 4.7 接口就绪后替换占位；as-of 页面在报表口径确认（R3-02）前保持禁用态。
 */
export function CommissionLayout() {
  const { t } = useI18n();
  useDocumentTitle('nav.commission');
  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">{t('commission.breadcrumb')}</p>
        <h1 className="text-xl font-semibold">Commission</h1>
        <p className="text-sm text-muted-foreground">{t('commission.desc')}</p>
      </div>
      <nav aria-label={t('commission.navAria')} className="flex flex-wrap gap-1 border-b">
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
