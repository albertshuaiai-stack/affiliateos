import { useEffect } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import { TrafficSourceAccountsPage } from './TrafficSourceAccountsPage';
import { TrafficSourcesPage } from './TrafficSourcesPage';
import { WebhookTokensSection } from './WebhookTokensSection';

/**
 * 集成与流量源（`/w/:ws/settings/integrations`；小舍设置页 IA）：
 * - `#traffic-sources`（只读，campaigns:read）；
 * - `#traffic-source-accounts`（创建/轮换/吊销，需 campaigns:manage）；
 * - 旧路径 `/settings/traffic-sources`、`/settings/traffic-source-accounts` 由路由重定向到此（带锚点）。
 */
export function IntegrationsPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const location = useLocation();
  const canManageCampaigns = useCan('campaigns:manage');

  useEffect(() => {
    if (!location.hash) return;
    const target = document.getElementById(location.hash.slice(1));
    if (target && typeof target.scrollIntoView === 'function') {
      target.scrollIntoView({ block: 'start' });
    }
  }, [location.hash]);

  return (
    <div className="space-y-6">
      <Link
        to={`/w/${ws}/settings`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('settings.integrations.back')}
      </Link>
      <div>
        <h1 className="text-xl font-semibold">{t('settings.integrations.title')}</h1>
        <p className="text-sm text-muted-foreground">{t('settings.integrations.desc')}</p>
      </div>
      <section id="traffic-sources" className="scroll-mt-4 space-y-2">
        <TrafficSourcesPage />
      </section>
      <section id="traffic-source-accounts" className="scroll-mt-4 space-y-2">
        {canManageCampaigns ? (
          <TrafficSourceAccountsPage />
        ) : (
          <p className="text-sm text-muted-foreground">
            {t('settings.integrations.accountsNoPerm')}
          </p>
        )}
      </section>
      <section id="webhook-tokens" className="scroll-mt-4 space-y-4 border-t pt-4">
        <WebhookTokensSection />
      </section>
    </div>
  );
}
