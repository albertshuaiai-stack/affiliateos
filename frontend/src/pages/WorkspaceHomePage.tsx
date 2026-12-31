import { Link, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listWorkspaces } from '@/api/workspaces';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { FirstRunChecklist } from '@/features/dashboard/FirstRunChecklist';
import { useCan, useWorkspaceMe } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import { queryKeys } from '@/lib/queryKeys';
import { roleLabel, statusLabel } from '@/lib/statusLabels';

/** 工作区首页：欢迎信息 + 「下一步可以做什么」入口（按权限显示）。 */
export function WorkspaceHomePage() {
  const { t, locale } = useI18n();
  useDocumentTitle('nav.home');
  const { ws = '' } = useParams<{ ws: string }>();
  const me = useWorkspaceMe();
  const authMe = useAuthMe();
  const canReadAffiliate = useCan('affiliate:read');
  const canReadCampaigns = useCan('campaigns:read');
  const canReadTracking = useCan('tracking:read');
  const workspacesQuery = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });
  const workspace = workspacesQuery.data?.find((item) => item.id === ws);

  return (
    <div className="space-y-4">
      <div>
        <p className="text-xs text-muted-foreground">{t('home.breadcrumb')}</p>
        <h1 className="text-xl font-semibold">{workspace?.name ?? ws}</h1>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">
              {authMe.data?.email
                ? t('home.welcomeWith', { email: authMe.data.email })
                : t('home.welcome')}
            </h2>
          </CardTitle>
          <CardDescription>{t('home.sub')}</CardDescription>
        </CardHeader>
        <CardContent className="space-y-2 text-sm leading-6 text-muted-foreground">
          <p>
            {t('home.membership', {
              status: statusLabel(me.membershipStatus, locale),
              roles:
                me.roleCodes
                  .map((code) => roleLabel(code, locale))
                  .join(t('profile.listSeparator')) || '—',
            })}
          </p>
          <p>{t('home.navHint')}</p>
          <p className="text-xs">{t('home.visibility')}</p>
        </CardContent>
      </Card>
      <FirstRunChecklist />
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('home.nextTitle')}</h2>
          </CardTitle>
          <CardDescription>{t('home.nextDesc')}</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-wrap gap-x-6 gap-y-2 text-sm">
          {canReadAffiliate ? (
            <>
              <Link
                to={`/w/${ws}/affiliate/networks`}
                className="text-primary underline-offset-4 hover:underline"
              >
                {t('home.linkNetworks')}
              </Link>
              <Link
                to={`/w/${ws}/affiliate/accounts`}
                className="text-primary underline-offset-4 hover:underline"
              >
                {t('home.linkAccounts')}
              </Link>
              <Link
                to={`/w/${ws}/affiliate/offers`}
                className="text-primary underline-offset-4 hover:underline"
              >
                {t('home.linkOffers')}
              </Link>
            </>
          ) : null}
          {canReadCampaigns ? (
            <Link
              to={`/w/${ws}/campaigns`}
              className="text-primary underline-offset-4 hover:underline"
            >
              {t('home.linkCampaigns')}
            </Link>
          ) : null}
          {canReadTracking ? (
            <Link
              to={`/w/${ws}/tracking`}
              className="text-primary underline-offset-4 hover:underline"
            >
              {t('home.linkTracking')}
            </Link>
          ) : null}
          <Link
            to={`/w/${ws}/settings`}
            className="text-primary underline-offset-4 hover:underline"
          >
            {t('home.linkSettings')}
          </Link>
        </CardContent>
      </Card>
    </div>
  );
}
