import { EmptyState } from '@/components/feedback/EmptyState';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/I18nProvider';

/**
 * 收入报表（4.10 revenue，`/analytics/revenue`）：
 * 利润披露口径（R3-05：不得把未含其他成本的结果冒充完整净利润）未确认前保持禁用态——
 * 不做利润披露页面、不展示利润相关数字（避免口径不完整造成误读）。
 */
export function AnalyticsRevenuePage() {
  const { t } = useI18n();
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('analytics.revenue.title')}</h2>
        </CardTitle>
        <CardDescription>{t('analytics.revenue.gate')}</CardDescription>
      </CardHeader>
      <CardContent>
        <EmptyState
          title={t('analytics.revenue.gateTitle')}
          description={t('analytics.revenue.gateDesc')}
        />
      </CardContent>
    </Card>
  );
}
