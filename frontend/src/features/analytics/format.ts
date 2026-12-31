import type { BadgeVariant } from '@/components/ui/badge';
import { getCurrentLocale, type Locale } from '@/i18n';

/**
 * 4.10.4 报表展示格式化（非组件，独立文件以满足 react-refresh lint；组件在 report.tsx）。
 * 金额/比率为后端 6 位 HALF_UP 字符串；前端只做展示格式化（不做金额汇总/换算）；NULL → 「—」，不显示 0 充数。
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

export function formatCount(value: number | null | undefined, locale?: Locale): string {
  if (value === null || value === undefined) return '—';
  return new Intl.NumberFormat(locale ?? getCurrentLocale()).format(value);
}
