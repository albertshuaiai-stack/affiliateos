import type { AnalyticsKpis, AnalyticsReportMeta, AnalyticsTotals } from '@/api/analytics';
import { Badge } from '@/components/ui/badge';
import { useI18n } from '@/i18n/useI18n';
import { useAnalyticsTimeZone } from './timezone';
import { formatDateTime } from '@/lib/format';
import { dataStateLabel, flagLabel } from '@/lib/statusLabels';
import {
  formatCount,
  formatMoney,
  formatRatio,
  formatRatioPercent,
  reportStateVariant,
} from './format';

/**
 * 4.10.4 报表公共展示组件（概览 KPI / 表现页；非组件 helper 在 format.ts）：
 * - 金额/比率为后端 6 位 HALF_UP 字符串，前端只做展示格式化；NULL → 「—」，不显示 0 充数；
 * - dataState 四态 + flags（词典 v1.1 中文/英文）+ 后端 meta.disclosure（R3-05）：
 *   中文界面原样展示后端 disclosure；英文界面用英文模板（与中文同义，含否定句/排除项）+ 原文折叠。
 */

/** 数据状态 + flags + 时间窗/币种/公式版本/时区 + 刷新信息（R3-05 第 3 点必须带）。 */
export function ReportMetaBar({ meta }: { meta: AnalyticsReportMeta }) {
  const { locale, t } = useI18n();
  const timeZone = useAnalyticsTimeZone();
  return (
    <div className="space-y-2 rounded-md border bg-muted/30 p-3 text-xs">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-muted-foreground">{t('analytics.report.dataState')}</span>
        <Badge variant={reportStateVariant(meta.dataState)} title={meta.dataState}>
          {dataStateLabel(meta.dataState, locale)}
        </Badge>
        {meta.flags.length > 0 ? (
          <>
            <span className="text-muted-foreground">{t('analytics.report.flags')}</span>
            {meta.flags.map((flag) => (
              <Badge key={flag} variant="warning" title={flag}>
                {flagLabel(flag, locale)}
              </Badge>
            ))}
          </>
        ) : null}
      </div>
      <div className="flex flex-wrap gap-x-4 gap-y-1 text-muted-foreground">
        <span>{t('analytics.report.timeRange', { from: meta.dateFrom, to: meta.dateTo })}</span>
        <span>
          {t('analytics.report.currency', {
            currency: meta.currency ?? t('analytics.report.currencyBy'),
          })}
        </span>
        <span>{t('analytics.report.formula', { version: meta.formulaVersion })}</span>
        <span>
          {t('analytics.report.lastSuccess', {
            time: formatDateTime(meta.freshness?.lastSuccessAt, { timeZone }),
          })}
        </span>
        <span>
          {t('analytics.report.maxMetricDate', { date: meta.freshness?.maxMetricDate ?? '—' })}
        </span>
        {meta.timezoneNote ? (
          <span>
            {t('analytics.report.timezoneNote', {
              note: locale === 'zh-CN' ? meta.timezoneNote : t('analytics.report.timezoneNoteEn'),
            })}
          </span>
        ) : null}
        <span>
          {t('analytics.report.generatedAt', {
            time: formatDateTime(meta.generatedAt, { timeZone }),
          })}
        </span>
      </div>
    </div>
  );
}

/** 披露（R3-05）：中文 = 后端 meta.disclosure 原样；英文 = 英文模板（同义、含否定句与排除项）+ 原文折叠。 */
export function ReportDisclosure({ meta }: { meta: AnalyticsReportMeta }) {
  const { locale, t } = useI18n();
  if (locale === 'zh-CN') {
    return (
      <div className="rounded-md border-l-4 border-l-warning bg-muted/40 p-3">
        <p className="text-xs font-medium text-foreground">{t('analytics.report.disclosure')}</p>
        <p className="mt-1 text-xs leading-5 text-foreground">{meta.disclosure}</p>
      </div>
    );
  }
  return (
    <div className="rounded-md border-l-4 border-l-warning bg-muted/40 p-3">
      <p className="text-xs font-medium text-foreground">{t('analytics.report.disclosure')}</p>
      <p className="mt-1 text-xs leading-5 text-foreground">{t('analytics.report.disclosureEn')}</p>
      <p className="mt-1 text-xs leading-5 text-muted-foreground">
        {t('analytics.report.timeRange', { from: meta.dateFrom, to: meta.dateTo })}
      </p>
      <details className="mt-2 text-xs text-muted-foreground">
        <summary className="cursor-pointer">{t('analytics.report.disclosureOriginal')}</summary>
        <p className="mt-1 leading-5">{meta.disclosure}</p>
      </details>
    </div>
  );
}

interface MetricGridProps {
  totals: AnalyticsTotals;
  kpis: AnalyticsKpis;
  currency: string;
}

/** 核心指标（单币种）：NULL 显示「—」，不显示 0 充数；不跨币种合计。 */
export function MetricGrid({ totals, kpis, currency }: MetricGridProps) {
  const { t } = useI18n();
  const items: { label: string; value: string; hint?: string }[] = [
    { label: t('analytics.kpi.cost'), value: formatMoney(totals.cost, currency) },
    { label: t('analytics.kpi.impressions'), value: formatCount(totals.impressions) },
    { label: t('analytics.kpi.clicks'), value: formatCount(totals.clicks) },
    { label: t('analytics.kpi.ctr'), value: formatRatioPercent(kpis.ctr) },
    { label: t('analytics.kpi.convApproved'), value: formatCount(totals.conversions.approved) },
    { label: t('analytics.kpi.cvr'), value: formatRatioPercent(kpis.cvr) },
    {
      label: t('analytics.kpi.commissionApproved'),
      value: formatMoney(totals.commission.approved, currency),
    },
    { label: t('analytics.kpi.cpa'), value: formatMoney(kpis.cpa, currency) },
    { label: t('analytics.kpi.epc'), value: formatMoney(kpis.epc, currency) },
    { label: t('analytics.kpi.roas'), value: formatRatio(kpis.roas) },
    { label: t('analytics.kpi.roi'), value: formatRatio(kpis.roi) },
    {
      label: t('analytics.kpi.contribution'),
      value: formatMoney(kpis.contributionMargin, currency),
      hint: t('analytics.kpi.contributionHint'),
    },
  ];
  return (
    <div className="space-y-3">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {items.map((item) => (
          <div key={item.label} className="rounded-md border bg-card p-3">
            <p className="text-xs text-muted-foreground">{item.label}</p>
            <p className="mt-1 font-mono text-base font-medium" title={item.value}>
              {item.value}
            </p>
            {item.hint ? <p className="mt-1 text-xs text-muted-foreground">{item.hint}</p> : null}
          </div>
        ))}
      </div>
      <p className="text-xs text-muted-foreground">
        {t('analytics.kpi.notInKpi', {
          pending: formatCount(totals.conversions.pending),
          rejected: formatCount(totals.conversions.rejected),
          reversed: formatCount(totals.conversions.reversed),
          unmatched: formatCount(totals.unmatched.conversions),
          commission: formatMoney(totals.unmatched.commission, currency),
        })}
      </p>
    </div>
  );
}
