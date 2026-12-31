import { useState } from 'react';
import { NavLink, Outlet, useParams } from 'react-router';
import { isRefreshStorageShared } from '@/api/session';
import { LogoutButton } from '@/features/auth/LogoutButton';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { usePermissions } from '@/features/workspace/workspace-context';
import { WorkspaceSwitcher } from '@/features/workspace/WorkspaceSwitcher';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { useI18n } from '@/i18n/I18nProvider';
import type { MessageKey } from '@/i18n';
import { env } from '@/lib/env';
import { cn } from '@/lib/utils';
import { timeZoneBadge, timeZoneOptions } from '@/i18n/timezone';

interface NavItem {
  labelKey: MessageKey;
  /** 相对 /w/:ws 的子路径（空串 = 工作区首页） */
  suffix: string;
  /** UI 门控权限码（来自 G1 permissions[]；无权限码的项对所有成员可见） */
  permission?: string;
}

const NAV_ITEMS: NavItem[] = [
  { labelKey: 'nav.home', suffix: '' },
  { labelKey: 'nav.affiliate', suffix: 'affiliate', permission: 'affiliate:read' },
  { labelKey: 'nav.campaigns', suffix: 'campaigns', permission: 'campaigns:read' },
  { labelKey: 'nav.tracking', suffix: 'tracking', permission: 'tracking:read' },
  { labelKey: 'nav.commission', suffix: 'commission', permission: 'commission:read' },
  { labelKey: 'nav.analytics', suffix: 'analytics', permission: 'analytics:read' },
  { labelKey: 'nav.settings', suffix: 'settings' },
];

/**
 * 应用外壳：顶栏（工作区切换器 / 语言 / 时区 / 用户 / 退出登录）+ 按权限渲染的左侧导航 + 内容区。
 * i18n（v1.4 §6.6/§6.7）：顶栏语言切换（即时生效，不刷新）、显示时区徽标与手动覆盖（ao.tz 持久化）。
 */
export function AppShell() {
  const { ws = '' } = useParams<{ ws: string }>();
  const permissions = usePermissions();
  const authMe = useAuthMe();
  const { t, locale, setLocale, timeZone, timeZoneOverride, setTimeZoneOverride } = useI18n();
  const [tzOpen, setTzOpen] = useState(false);
  const [tzDraft, setTzDraft] = useState('');
  const visibleItems = NAV_ITEMS.filter(
    (item) => !item.permission || permissions.includes(item.permission),
  );
  const multiTabEnabled = isRefreshStorageShared();
  const zoneOptions = timeZoneOptions();

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:top-2 focus:left-2 focus:z-50 focus:rounded-md focus:bg-primary focus:px-3 focus:py-2 focus:text-sm focus:text-primary-foreground"
      >
        {t('shell.skipToMain')}
      </a>
      <header className="flex h-14 shrink-0 items-center gap-4 border-b bg-card px-6">
        <span className="text-base font-semibold">{env.appName}</span>
        <WorkspaceSwitcher currentWorkspaceId={ws} />
        <div className="ml-auto flex items-center gap-3 text-sm">
          {authMe.data ? (
            <span className="text-muted-foreground" title={authMe.data.userId}>
              {authMe.data.email}
            </span>
          ) : null}
          <div
            role="group"
            aria-label={t('shell.languageAria')}
            className="flex items-center gap-1"
          >
            <button
              type="button"
              aria-pressed={locale === 'zh-CN'}
              onClick={() => setLocale('zh-CN')}
              className={cn(
                'rounded px-2 py-1 text-xs',
                locale === 'zh-CN'
                  ? 'bg-accent font-medium text-accent-foreground'
                  : 'text-muted-foreground hover:bg-accent/60 hover:text-foreground',
              )}
            >
              中文
            </button>
            <button
              type="button"
              aria-pressed={locale === 'en'}
              onClick={() => setLocale('en')}
              className={cn(
                'rounded px-2 py-1 text-xs',
                locale === 'en'
                  ? 'bg-accent font-medium text-accent-foreground'
                  : 'text-muted-foreground hover:bg-accent/60 hover:text-foreground',
              )}
            >
              English
            </button>
          </div>
          <button
            type="button"
            title={t('shell.timezoneAria')}
            onClick={() => {
              setTzDraft(timeZoneOverride ?? '');
              setTzOpen(true);
            }}
            className="rounded border border-input px-2 py-1 font-mono text-xs text-muted-foreground hover:bg-accent/60 hover:text-foreground"
          >
            {timeZoneBadge(timeZone, locale)}
          </button>
          <LogoutButton />
        </div>
      </header>
      {!multiTabEnabled ? (
        <div
          role="status"
          className="border-b border-warning/40 bg-warning/10 px-6 py-2 text-xs text-foreground"
        >
          {t('shell.multiTabWarning')}
        </div>
      ) : null}
      <div className="flex min-h-0 flex-1">
        <aside className="w-[220px] shrink-0 border-r bg-card p-4">
          <nav aria-label={t('shell.navAria')}>
            <ul className="space-y-1">
              {visibleItems.map((item) => (
                <li key={item.suffix}>
                  <NavLink
                    to={item.suffix === '' ? `/w/${ws}` : `/w/${ws}/${item.suffix}`}
                    end={item.suffix === ''}
                    className={({ isActive }) =>
                      cn(
                        'block rounded-md px-3 py-2 text-sm transition-colors',
                        isActive
                          ? 'bg-accent font-medium text-accent-foreground'
                          : 'text-muted-foreground hover:bg-accent/60 hover:text-foreground',
                      )
                    }
                  >
                    {t(item.labelKey)}
                  </NavLink>
                </li>
              ))}
            </ul>
          </nav>
          <p className="mt-4 px-3 text-xs leading-5 text-muted-foreground">{t('shell.navHint')}</p>
        </aside>
        <main id="main-content" className="min-w-0 flex-1 p-6">
          <Outlet />
        </main>
      </div>

      <Dialog
        open={tzOpen}
        onClose={() => setTzOpen(false)}
        labelledBy="shell-timezone-title"
        describedBy="shell-timezone-description"
      >
        <h2 id="shell-timezone-title" className="text-base font-semibold">
          {t('shell.timezoneTitle')}
        </h2>
        <p id="shell-timezone-description" className="mt-1 text-sm text-muted-foreground">
          {t('shell.timezoneDesc')}
        </p>
        <div className="mt-4 space-y-1.5">
          <Label htmlFor="shell-timezone-select">{t('shell.timezoneTitle')}</Label>
          <Select
            id="shell-timezone-select"
            value={tzDraft}
            onChange={(event) => setTzDraft(event.target.value)}
          >
            <option value="">{t('timezone.auto')}</option>
            {zoneOptions.map((zone) => (
              <option key={zone} value={zone}>
                {zone}
              </option>
            ))}
          </Select>
        </div>
        <div className="mt-4 flex justify-end gap-2">
          <Button variant="outline" onClick={() => setTzOpen(false)}>
            {t('shell.cancel')}
          </Button>
          <Button
            onClick={() => {
              setTimeZoneOverride(tzDraft || null);
              setTzOpen(false);
            }}
          >
            {t('shell.save')}
          </Button>
        </div>
      </Dialog>
    </div>
  );
}
