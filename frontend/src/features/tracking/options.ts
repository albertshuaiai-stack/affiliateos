import type { DecimalValue } from '@/api/tracking';
import { getCurrentLocale } from '@/i18n';

/** 4.6 Tracking 展示辅助（纯函数，不做金额/指标计算）。 */
export const CONVERSION_STATUSES = ['PENDING', 'APPROVED', 'REJECTED', 'REVERSED'] as const;
export const MATCH_STATUSES = ['MATCHED', 'UNMATCHED', 'AMBIGUOUS'] as const;
export const ATTRIBUTION_LEVELS = ['AD', 'CLICK', 'ADGROUP', 'CAMPAIGN', 'NONE'] as const;

export const ATTRIBUTION_LEVEL_LABELS: Record<string, string> = {
  AD: '广告级',
  CLICK: '点击级',
  ADGROUP: '广告组级',
  CAMPAIGN: '活动级',
  NONE: '无归因',
};

const ATTRIBUTION_LEVEL_LABELS_EN: Record<string, string> = {
  AD: 'Ad',
  CLICK: 'Click',
  ADGROUP: 'Ad group',
  CAMPAIGN: 'Campaign',
  NONE: 'No attribution',
};

export function attributionLevelLabel(value: string | null | undefined): string {
  if (!value) return '—';
  const map =
    getCurrentLocale() === 'zh-CN' ? ATTRIBUTION_LEVEL_LABELS : ATTRIBUTION_LEVEL_LABELS_EN;
  return map[value] ?? value;
}

/** 金额/指标展示：null/空 → '—'；不换算、不四舍五入（后端 BigDecimal 以字符串为准）。 */
export function moneyText(value: DecimalValue, currency?: string | null): string {
  if (value === null || value === undefined || value === '') return '—';
  const text = String(value);
  return currency ? `${text} ${currency}` : text;
}

export function metricText(value: DecimalValue): string {
  if (value === null || value === undefined || value === '') return '—';
  return String(value);
}

export function countText(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  return String(value);
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : String(n);
}

/** 本地日期 yyyy-MM-dd（用于日期筛选默认值；跨时区归属以后端 campaignLocalDate 为准）。 */
export function isoDate(date: Date): string {
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`;
}

export function todayIso(): string {
  return isoDate(new Date());
}

export function daysAgoIso(days: number): string {
  const date = new Date();
  date.setDate(date.getDate() - days);
  return isoDate(date);
}

/** 默认日期范围：最近 7 天（含今天）。 */
export function defaultDateRange(): { dateFrom: string; dateTo: string } {
  return { dateFrom: daysAgoIso(6), dateTo: todayIso() };
}

export function isIsoDate(value: string): boolean {
  return /^\d{4}-\d{2}-\d{2}$/.test(value);
}

/** 账户时区显示：时间戳本身是 UTC；列表/详情以 UTC 展示并提示（后端未返回账户时区）。 */
export function formatInstant(value: string | null | undefined): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return `${isoDate(date)} ${pad2(date.getHours())}:${pad2(date.getMinutes())}`;
}
