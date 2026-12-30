import { EmptyState } from '@/components/feedback/EmptyState';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/**
 * 收入报表（4.10 revenue，`/analytics/revenue`）：
 * 利润披露口径（R3-05：不得把未含其他成本的结果冒充完整净利润）未确认前保持禁用态——
 * 不做利润披露页面、不展示利润相关数字（避免口径不完整造成误读）。
 */
export function AnalyticsRevenuePage() {
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">收入报表</h2>
        </CardTitle>
        <CardDescription>暂未开放（门禁占位）</CardDescription>
      </CardHeader>
      <CardContent>
        <EmptyState
          title="收入报表暂未开放"
          description="收入与利润口径仍在确认中；为避免口径不完整造成误读，暂不展示利润相关指标。口径确认后会在此展示按时间 / Offer / Campaign / 平台的收入视图。"
        />
      </CardContent>
    </Card>
  );
}
