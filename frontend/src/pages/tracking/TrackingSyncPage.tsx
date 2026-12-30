import { EmptyState } from '@/components/feedback/EmptyState';
import { Card, CardContent } from '@/components/ui/card';

/**
 * 同步与数据质量（4.6，`/tracking/sync`）—— 日完整性 / 数据新鲜度 / 质量事件：
 * 4.6.4 已并入 main 的读接口只有转化与对账；同步状态类接口尚未提供，此页先给「即将开放」空态。
 */
export function TrackingSyncPage() {
  return (
    <Card>
      <CardContent className="pt-6">
        <EmptyState
          title="同步与数据完整性即将开放"
          description="日完整性、数据新鲜度与数据质量事件将在后续版本提供；当前可在「转化」与「对账」查看已入库数据。"
        />
      </CardContent>
    </Card>
  );
}
