import { EmptyState } from '@/components/feedback/EmptyState';
import { useI18n } from '@/i18n/useI18n';
import { Card, CardContent } from '@/components/ui/card';

/**
 * 同步与数据质量（4.6，`/tracking/sync`）—— 日完整性 / 数据新鲜度 / 质量事件：
 * 4.6.4 已并入 main 的读接口只有转化与对账；同步状态类接口尚未提供，此页先给「即将开放」空态。
 */
export function TrackingSyncPage() {
  const { t } = useI18n();
  return (
    <Card>
      <CardContent className="pt-6">
        <EmptyState title={t('tracking.sync.title')} description={t('tracking.sync.desc')} />
      </CardContent>
    </Card>
  );
}
