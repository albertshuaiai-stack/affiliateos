import { NavLink, Outlet } from 'react-router';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';
import { cn } from '@/lib/utils';

/**
 * 设置模块布局（小舍设置页 IA 对齐稿 v1）：`/w/:ws/settings/*` 六个可见分区（通知设置 Phase B 不显示入口）。
 * 子导航按权限过滤；直达无权限路由由 router 的 RequirePermission 渲染 403 页。
 * 入口 `/settings` → 重定向 `/settings/profile`（router 层）。i18n v1.4：分区/说明/面包屑走字典。
 */
export function SettingsLayout() {
  const { t } = useI18n();
  const canMembersRead = useCan('members:read');
  const canMembersInvite = useCan('members:invite');
  const canWorkspaceRead = useCan('workspace:read');
  const canAuditRead = useCan('audit:read');
  const canCampaignsRead = useCan('campaigns:read');

  const allTabs: { to: string; labelKey: MessageKey; visible: boolean }[] = [
    { to: 'profile', labelKey: 'settings.tab.profile', visible: true },
    { to: 'members', labelKey: 'settings.tab.members', visible: canMembersRead },
    { to: 'invitations', labelKey: 'settings.tab.invitations', visible: canMembersInvite },
    { to: 'workspace', labelKey: 'settings.tab.workspace', visible: canWorkspaceRead },
    { to: 'audit', labelKey: 'settings.tab.audit', visible: canAuditRead },
    {
      to: 'integrations',
      labelKey: 'settings.tab.integrations',
      visible: canCampaignsRead,
    },
  ];
  const tabs = allTabs.filter((tab) => tab.visible);

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">{t('settings.breadcrumb')}</p>
        <h1 className="text-xl font-semibold">{t('settings.title')}</h1>
        <p className="text-sm text-muted-foreground">{t('settings.desc')}</p>
      </div>
      <nav aria-label={t('settings.navAria')} className="flex flex-wrap gap-1 border-b">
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
