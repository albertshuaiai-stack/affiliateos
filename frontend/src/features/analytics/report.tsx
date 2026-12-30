import type { AnalyticsKpis, AnalyticsReportMeta, AnalyticsTotals } from '@/api/analytics';
import { Badge, type BadgeVariant } from '@/components/ui/badge';
import { statusLabel } from '@/lib/statusLabels';

/**
 * 4.10.4 报表公共展示（概览 KPI / 表现页）：
 * - 金额/比率为后端 6 位 HALF_UP 字符串，前端只做展示格式化（不做金额算术）；NULL → 「—」，不显示 0 充数；
 * - dataState 四态（FINAL/PROVISIONAL/PARTIAL/UNKNOWN）+ flags（词典 v1.1 中文）+ 后端 meta.disclosure（R3-05，不自拼）。
 */

export function reportStateVariant(state: string): BadgeVariant {
  switch (state) {
    case 'FINAL':
      return 'success';
    case 'PROVISIONAL':
      return 'info';
    case 'PARTIAL':
      return 'warning';
    case 'UNKNOWN':
      return 'secondary';
    default:
      return 'outline';
  }
}

/** 展示用小数（仅展示格式化：四舍五入到 maxFraction 位；不参与金额汇总/换算）。NULL → 「—」。 */
export function formatDecimal(value: string | null | undefined, maxFraction = 2): string {
  if (value === null || value === undefined || value === '') return '—';
  const parsed = Number(value);
  if (!Number.isFinite(parsed)) return '—';
  return parsed.toFixed(maxFraction);
}

export function formatMoney(value: string | null | undefined, currency?: string | null): string {
  const text = formatDecimal(value);
  if (text === '—') return text;
  return currency ? `${text} ${currency}` : text;
}

export function formatRatioPercent(value: string | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—';
  const parsed = Number(value);
  if (!Number.isFinite(parsed)) return '—';
  return `${(parsed * 100).toFixed(2)}%`;
}

export function formatRatio(value: string | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—';
  const parsed = Number(value);
  if (!Number.isFinite(parsed)) return '—';
  return parsed.toFixed(2);
}

export function formatCount(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  return value.toLocaleString('zh-CN');
}

/** 数据状态 + flags + 时间窗/币种/公式版本/时区 + 刷新信息（R3-05 第 3 点必须带）。 */
export function ReportMetaBar({ meta }: { meta: AnalyticsReportMeta }) {
  return (
    <div className="space-y-2 rounded-md border bg-muted/30 p-3 text-xs">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-muted-foreground">数据状态</span>
        <Badge variant={reportStateVariant(meta.dataState)} title={meta.dataState}>
          {statusLabel(meta.dataState)}
        </Badge>
        {meta.flags.length > 0 ? (
          <>
            <span className="text-muted-foreground">数据提示</span>
            {meta.flags.map((flag) => (
              <Badge key={flag} variant="warning" title={flag}>
                {statusLabel(flag)}
              </Badge>
            ))}
          </>
        ) : null}
      </div>
      <div className="flex flex-wrap gap-x-4 gap-y-1 text-muted-foreground">
        <span>
          时间窗：{meta.dateFrom} ~ {meta.dateTo}
        </span>
        <span>币种：{meta.currency ?? '按币种分列'}</span>
        <span>公式版本：{meta.formulaVersion}</span>
        <span>最近刷新成功：{formatDateTimeText(meta.freshness?.lastSuccessAt)}</span>
        <span>最大指标日：{meta.freshness?.maxMetricDate ?? '—'}</span>
        {meta.timezoneNote ? <span>时区说明：{meta.timezoneNote}</span> : null}
        <span>生成于：{formatDateTimeText(meta.generatedAt)}</span>
      </div>
    </div>
  );
}

function formatDateTimeText(value: string | null | undefined): string {
  if (!value) return '—';
  return value
    .replace('T', ' ')
    .replace(/\.\d+Z$/, 'Z')
    .replace('Z', ' UTC');
}

/** 后端 meta.disclosure 原样展示（R3-05；不自拼披露文案）。 */
export function ReportDisclosure({ meta }: { meta: AnalyticsReportMeta }) {
  return (
    <div className="rounded-md border-l-4 border-l-warning bg-muted/40 p-3">
      <p className="text-xs font-medium text-foreground">口径说明</p>
      <p className="mt-1 text-xs leading-5 text-foreground">{meta.disclosure}</p>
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
  const items: { label: string; value: string; hint?: string }[] = [
    { label: '花费', value: formatMoney(totals.cost, currency) },
    { label: '展示', value: formatCount(totals.impressions) },
    { label: '点击', value: formatCount(totals.clicks) },
    { label: '点击率（CTR）', value: formatRatioPercent(kpis.ctr) },
    { label: '转化（已批准）', value: formatCount(totals.conversions.approved) },
    { label: '转化率（CVR）', value: formatRatioPercent(kpis.cvr) },
    { label: '已批准佣金', value: formatMoney(totals.commission.approved, currency) },
    { label: '单次转化成本（CPA）', value: formatMoney(kpis.cpa, currency) },
    { label: '单次点击收益（EPC）', value: formatMoney(kpis.epc, currency) },
    { label: '广告支出回报（ROAS）', value: formatRatio(kpis.roas) },
    { label: '投资回报率（ROI）', value: formatRatio(kpis.roi) },
    {
      label: '贡献毛利（估算）',
      value: formatMoney(kpis.contributionMargin, currency),
      hint: '已批准佣金（折算）− 广告花费；不是净利润，未含其他成本',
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
        未进 KPI：待处理转化 {formatCount(totals.conversions.pending)} ｜ 已拒绝{' '}
        {formatCount(totals.conversions.rejected)} ｜ 已冲正{' '}
        {formatCount(totals.conversions.reversed)}
        ；未归因（已排除）转化 {formatCount(totals.unmatched.conversions)}（佣金{' '}
        {formatMoney(totals.unmatched.commission, currency)}）。
      </p>
    </div>
  );
}
