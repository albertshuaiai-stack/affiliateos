import { EmptyState } from '@/components/feedback/EmptyState';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/**
 * 数据看板概览（4.10 overview，`/analytics/overview`）：接口就绪前的只读占位。
 * 数据接口就绪后：KPI 卡（花费/点击/展示/转化分状态/佣金〔已批准口径〕/ROAS·EPC·CPA）+ 时间范围 + 过滤 +
 * 数据截至/完整性徽标 + 手动刷新（不自动轮询）；刷新按同步返回 200 契约处理（等 4.10 合入后按实际路径对齐）。
 * 当前占位：不展示任何数字、不调用接口（刷新按钮禁用，仅示意位置）。
 */
export function AnalyticsOverviewPage() {
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">数据看板</h2>
        </CardTitle>
        <CardDescription>暂未开放（数据接口就绪后接入）</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <EmptyState
          title="数据看板暂未开放"
          description="数据接口就绪后会在此展示核心指标（花费、点击、转化、佣金与回报指标）与数据截至时间；当前不展示任何试算数字。"
        />
        <div className="flex flex-wrap items-center gap-2">
          <Button
            size="sm"
            variant="outline"
            disabled
            title="数据接口就绪后可用：手动刷新（不自动轮询）"
          >
            刷新数据
          </Button>
          <span className="text-xs text-muted-foreground">
            数据接口就绪后支持手动刷新（不自动轮询）；当前为占位按钮。
          </span>
        </div>
      </CardContent>
    </Card>
  );
}
