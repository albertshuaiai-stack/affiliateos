import { getCurrentLocale, type Locale } from '@/i18n';
import { getDisplayTimeZone } from '@/i18n/timezone';

/**
 * 展示格式化（设计 16 v1.4 §6.4/§6.6/§6.7）：
 * - 时间戳（Instant）：按显示时区（手动覆盖 ao.tz > 浏览器 IANA，含 DST）与当前 locale 用 Intl 输出 `YYYY-MM-DD HH:mm:ss`（24h）；
 * - `LocalDate`（指标日/生效日等 `YYYY-MM-DD`）**不转时区**，原样展示；
 * - 金额仍为 API 字符串（不做浮点运算/换算）；数字用 Intl.NumberFormat。
 */
export interface DateTimeOptions {
  locale?: Locale;
  timeZone?: string;
}

/** 时间戳展示：显示时区 + locale；空/非法 → 「—」/原值。 */
export function formatDateTime(
  value: string | null | undefined,
  options: DateTimeOptions = {},
): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  const locale = options.locale ?? getCurrentLocale();
  const timeZone = options.timeZone ?? getDisplayTimeZone();
  const parts = new Intl.DateTimeFormat(locale, {
    timeZone,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(date);
  const get = (type: string) => parts.find((part) => part.type === type)?.value ?? '';
  return `${get('year')}-${get('month')}-${get('day')} ${get('hour')}:${get('minute')}:${get('second')}`;
}

/** 时区偏移缩写（如 GMT+8 → UTC+8；UTC → UTC）。 */
export function timeZoneOffsetLabel(value: string | Date, options: DateTimeOptions = {}): string {
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const locale = options.locale ?? getCurrentLocale();
  const timeZone = options.timeZone ?? getDisplayTimeZone();
  try {
    const parts = new Intl.DateTimeFormat(locale, {
      timeZone,
      timeZoneName: 'shortOffset',
    }).formatToParts(date);
    const name = parts.find((part) => part.type === 'timeZoneName')?.value ?? '';
    return name.replace(/^GMT/, 'UTC');
  } catch {
    return '';
  }
}

/** 时间戳 + 时区标注：`YYYY-MM-DD HH:mm:ss (UTC+8)`（需要显式标注时使用；title 可放 ISO UTC）。 */
export function formatDateTimeWithZone(
  value: string | null | undefined,
  options: DateTimeOptions = {},
): string {
  const text = formatDateTime(value, options);
  if (text === '—') return text;
  const offset = timeZoneOffsetLabel(value as string, options);
  return offset ? `${text} (${offset})` : text;
}

/** 数字（计数/序号）按 locale 格式化。 */
export function formatNumber(value: number, locale?: Locale): string {
  return new Intl.NumberFormat(locale ?? getCurrentLocale()).format(value);
}

/** 相对时间（时间戳类提示；不用于报表筛选边界）：刚过去/几分钟前/几小时前/几天前。 */
export function formatRelativeTime(
  value: string | null | undefined,
  options: DateTimeOptions & { now?: number } = {},
): string {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  const locale = options.locale ?? getCurrentLocale();
  const diffSeconds = Math.round((date.getTime() - (options.now ?? Date.now())) / 1000);
  const abs = Math.abs(diffSeconds);
  const rtf = new Intl.RelativeTimeFormat(locale, { numeric: 'auto' });
  if (abs < 60) return rtf.format(diffSeconds, 'second');
  if (abs < 3600) return rtf.format(Math.round(diffSeconds / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.round(diffSeconds / 3600), 'hour');
  return rtf.format(Math.round(diffSeconds / 86400), 'day');
}

/** 大额/小数字符串展示：直接原样输出（不做前端浮点运算；金额/费率以字符串展示）。 */
export function textOrDash(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  const text = String(value).trim();
  return text === '' ? '—' : text;
}
