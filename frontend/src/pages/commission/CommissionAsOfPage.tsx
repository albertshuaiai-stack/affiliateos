import { EmptyState } from '@/components/feedback/EmptyState';
import { useI18n } from '@/i18n/useI18n';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/**
 * 截至报表（4.7 as-of，`/commission/as-of`）：
 * 门禁 R3-02（业务发生时间 vs 系统记录时间）未关闭前保持禁用态——不做半口径报表、不展示任何数字。
 */
export function CommissionAsOfPage() {
  const { t } = useI18n();
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('commission.asOf.title')}</h2>
        </CardTitle>
        <CardDescription>{t('commission.asOf.gate')}</CardDescription>
      </CardHeader>
      <CardContent>
        <EmptyState
          title={t('commission.asOf.gateTitle')}
          description={t('commission.asOf.gateDesc')}
        />
      </CardContent>
    </Card>
  );
}
