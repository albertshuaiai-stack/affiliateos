import { EmptyState } from '@/components/feedback/EmptyState';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/**
 * 截至报表（4.7 as-of，`/commission/as-of`）：
 * 门禁 R3-02（业务发生时间 vs 系统记录时间）未关闭前保持禁用态——不做半口径报表、不展示任何数字。
 */
export function CommissionAsOfPage() {
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">截至报表（as-of）</h2>
        </CardTitle>
        <CardDescription>暂未开放（门禁占位）</CardDescription>
      </CardHeader>
      <CardContent>
        <EmptyState
          title="截至报表（as-of）暂未开放"
          description="报表口径（业务发生时间与系统记录时间的区分）仍在确认中；确认后会在此展示截至某一时点的佣金报表。当前不展示任何试算数字，避免口径不一致造成误读。"
        />
      </CardContent>
    </Card>
  );
}
