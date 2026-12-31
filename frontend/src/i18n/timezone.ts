import { readStored, writeStored } from './storage';

/**
 * 显示时区（设计 16 v1.4 §6.7 + 小产需求 v1 T1/T4）：
 * - 默认自动 = 浏览器 IANA 时区（Intl.DateTimeFormat().resolvedOptions().timeZone；不可用回退 UTC）；
 * - 可手动覆盖并持久化 `ao.tz`（'AUTO' = 自动；否则 IANA 时区）；非法值回退自动；
 * - 只改展示层：API 仍 UTC/ISO，LocalDate（指标日等）不转时区，业务口径不变；
 * - display_timezone（analytics 报表设置）为报表口径设置（后端），不改本展示时区（小产 v1 §3.2 T4）。
 */
export const TZ_STORAGE_KEY = 'ao.tz';
export const TZ_AUTO = 'AUTO';

export function browserTimeZone(): string {
  try {
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
    if (tz && isValidTimeZone(tz)) return tz;
  } catch {
    // ignore → fallback
  }
  return 'UTC';
}

export function isValidTimeZone(value: string): boolean {
  if (!value || value === TZ_AUTO) return false;
  try {
    new Intl.DateTimeFormat('en-US', { timeZone: value }).format(new Date(0));
    return true;
  } catch {
    return false;
  }
}

/** 读取手动覆盖（无/AUTO/非法 → null = 自动）。 */
export function readTimeZoneOverride(): string | null {
  const raw = readStored(TZ_STORAGE_KEY);
  if (!raw || raw === TZ_AUTO) return null;
  return isValidTimeZone(raw) ? raw : null;
}

let override: string | null = readTimeZoneOverride();

export function getTimeZoneOverride(): string | null {
  return override;
}

/** 当前生效的显示时区：手动覆盖 > 浏览器自动。 */
export function getDisplayTimeZone(): string {
  return override ?? browserTimeZone();
}

/** 设置手动覆盖（null = 恢复自动）；非法值 → 自动；写入 localStorage（'AUTO' 或 IANA）。 */
export function setTimeZoneOverride(value: string | null): string | null {
  const next = value && isValidTimeZone(value) ? value : null;
  override = next;
  writeStored(TZ_STORAGE_KEY, next ?? TZ_AUTO);
  return next;
}

/** 常用 IANA 时区列表（下拉）；优先 Intl.supportedValuesOf('timeZone')。 */
export function timeZoneOptions(): string[] {
  try {
    const supported = (
      Intl as unknown as { supportedValuesOf?: (key: string) => string[] }
    ).supportedValuesOf?.('timeZone');
    if (supported && supported.length > 0) return supported;
  } catch {
    // fallback
  }
  return [
    'UTC',
    'Asia/Shanghai',
    'Asia/Tokyo',
    'Asia/Singapore',
    'Europe/London',
    'Europe/Berlin',
    'America/New_York',
    'America/Chicago',
    'America/Denver',
    'America/Los_Angeles',
    'Australia/Sydney',
  ];
}

/** 时区徽标文本：`UTC+08:00 · Asia/Shanghai`（由 Intl 计算偏移；含 DST 规则）。 */
export function timeZoneBadge(timeZone: string, locale = 'en-US'): string {
  try {
    const parts = new Intl.DateTimeFormat(locale, {
      timeZone,
      timeZoneName: 'longOffset',
    }).formatToParts(new Date());
    const offset = parts.find((part) => part.type === 'timeZoneName')?.value ?? '';
    const short = offset.replace('GMT', 'UTC');
    return short ? `${short} · ${timeZone}` : timeZone;
  } catch {
    return timeZone;
  }
}
