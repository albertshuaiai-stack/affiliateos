import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { useWorkspaceMe } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/I18nProvider';
import { timeZoneBadge, timeZoneOptions } from '@/i18n/timezone';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import { roleLabel, statusLabel } from '@/lib/statusLabels';

/**
 * 我的资料（`/settings/profile`；登录即可看本人）：
 * 只读：邮箱、用户 ID（技术信息折叠）、成员状态/角色（当前语言标签）；
 * v1.4：偏好卡（语言 + 显示时区，仅本浏览器、即时生效；不改业务口径）。
 */
export function ProfilePage() {
  const authMe = useAuthMe();
  const me = useWorkspaceMe();
  const { t, locale, setLocale, timeZone, timeZoneOverride, setTimeZoneOverride } = useI18n();
  useDocumentTitle('profile.title');
  const zoneOptions = timeZoneOptions();

  return (
    <div className="space-y-4">
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('profile.title')}</h2>
          </CardTitle>
          <CardDescription>{t('profile.desc')}</CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm">
          <p>{t('profile.email', { email: authMe.data?.email ?? t('common.loading') })}</p>
          <p>
            {t('profile.membership', {
              status: statusLabel(me.membershipStatus, locale),
              roles:
                me.roleCodes
                  .map((code) => roleLabel(code, locale))
                  .join(t('profile.listSeparator')) || '—',
            })}
          </p>
          <p className="text-xs text-muted-foreground">{t('profile.notAvailable')}</p>
          <details className="rounded border bg-muted/30 p-2 text-xs">
            <summary className="cursor-pointer text-muted-foreground">
              {t('profile.techInfo')}
            </summary>
            <div className="mt-2 space-y-1">
              <p>{t('profile.workspaceId', { id: me.workspaceId })}</p>
              <p>{t('profile.userId', { id: authMe.data?.userId ?? '—' })}</p>
              <p>
                {t('profile.permissions', { n: me.permissions.length })}
                <span className="ml-1 font-mono break-all text-muted-foreground">
                  {me.permissions.join(', ') || '—'}
                </span>
              </p>
            </div>
          </details>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('prefs.title')}</h2>
          </CardTitle>
          <CardDescription>{t('prefs.desc')}</CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="flex flex-wrap items-center gap-3">
            <span className="text-sm">{t('prefs.language')}</span>
            <div
              role="group"
              aria-label={t('shell.languageAria')}
              className="flex items-center gap-1"
            >
              <Button
                size="sm"
                variant={locale === 'zh-CN' ? 'default' : 'outline'}
                aria-pressed={locale === 'zh-CN'}
                onClick={() => setLocale('zh-CN')}
              >
                {t('prefs.languageZh')}
              </Button>
              <Button
                size="sm"
                variant={locale === 'en' ? 'default' : 'outline'}
                aria-pressed={locale === 'en'}
                onClick={() => setLocale('en')}
              >
                {t('prefs.languageEn')}
              </Button>
            </div>
          </div>
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <Label htmlFor="prefs-timezone">{t('prefs.timeZone')}</Label>
              <span className="font-mono text-xs text-muted-foreground">
                {timeZoneBadge(timeZone, locale)}
              </span>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Select
                id="prefs-timezone"
                className="w-64"
                value={timeZoneOverride ?? ''}
                onChange={(event) => setTimeZoneOverride(event.target.value || null)}
              >
                <option value="">{t('timezone.auto')}</option>
                {zoneOptions.map((zone) => (
                  <option key={zone} value={zone}>
                    {zone}
                  </option>
                ))}
              </Select>
              <Button
                size="sm"
                variant="outline"
                disabled={!timeZoneOverride}
                onClick={() => setTimeZoneOverride(null)}
              >
                {t('prefs.restoreAuto')}
              </Button>
            </div>
            <p className="text-xs text-muted-foreground">{t('prefs.note')}</p>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('profile.rolesTitle')}</h2>
          </CardTitle>
          <CardDescription>{t('profile.rolesDesc')}</CardDescription>
        </CardHeader>
        <CardContent className="space-y-1 text-sm text-muted-foreground">
          <p>{t('profile.roleOwner')}</p>
          <p>{t('profile.roleAdmin')}</p>
          <p>{t('profile.roleMember')}</p>
        </CardContent>
      </Card>
    </div>
  );
}
