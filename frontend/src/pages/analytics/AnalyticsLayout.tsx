import { NavLink, Outlet } from 'react-router';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/I18nProvider';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import type { MessageKey } from '@/i18n';
import { cn } from '@/lib/utils';

const TABS = [
  { to: 'overview', labelKey: 'analytics.tab.overview', permission: undefined },
  { to: 'performance', labelKey: 'analytics.tab.performance', permission: undefined },
  { to: 'revenue', labelKey: 'analytics.tab.revenue', permission: undefined },
  { to: 'anomalies', labelKey: 'analytics.tab.anomalies', permission: undefined },
  { to: 'exports', labelKey: 'analytics.tab.exports', permission: 'analytics:export' },
] as const satisfies readonly { to: string; labelKey: MessageKey; permission?: string }[];

/**
 * Analytics 模块布局（4.10）：子导航 + Outlet；路由守卫 analytics:read（OWNER/ADMIN）；导出需 analytics:export。
 * 收入（R3-05 利润口径）/ 异常（4.10.5 未接入）仍为占位/门禁态；概览/表现/导出已接 4.10.4/4.10.6。
 * i18n v1.4：子导航/说明走字典；document.title = Analytics。
 */
export function AnalyticsLayout() {
  const canExport = useCan('analytics:export');
  const { t } = useI18n();
  useDocumentTitle('nav.analytics');
  const tabs = TABS.filter((tab) => !tab.permission || canExport);

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">{t('analytics.breadcrumb')}</p>
        <h1 className="text-xl font-semibold">Analytics</h1>
        <p className="text-sm text-muted-foreground">{t('analytics.desc')}</p>
      </div>
      <nav aria-label="Analytics" className="flex flex-wrap gap-1 border-b">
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
            {t(tab.labelKey)}
          </NavLink>
        ))}
      </nav>
      <Outlet />
    </div>
  );
}
