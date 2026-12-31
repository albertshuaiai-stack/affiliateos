import { en } from './en';
import { readStored, writeStored } from './storage';
import { zhCN, type MessageKey } from './zh-CN';

export type { MessageKey };
export { zhCN, en };

/** 支持的界面语言（设计 16 v1.4 §6.6）。 */
export type Locale = 'zh-CN' | 'en';
export const LANG_STORAGE_KEY = 'ao.lang';
export const SUPPORTED_LOCALES: readonly Locale[] = ['zh-CN', 'en'] as const;
export const APP_NAME = 'AffiliateOS';

const MESSAGES: Record<Locale, Record<MessageKey, string>> = {
  'zh-CN': zhCN,
  en,
};

/** 归一化语言值：zh* → zh-CN；其余 → en（API 值/浏览器语言/存储脏值均走这里）。 */
export function normalizeLocale(raw: string | null | undefined): Locale {
  if (raw && raw.toLowerCase().startsWith('zh')) return 'zh-CN';
  return 'en';
}

/** 浏览器偏好语言：navigator.languages[0] → navigator.language → en（设计 §6.6）。 */
export function browserLocale(): Locale {
  if (typeof navigator === 'undefined') return 'en';
  const language = navigator.languages?.[0] ?? navigator.language ?? 'en-US';
  return normalizeLocale(language);
}

/** 持久化偏好（无则为 null）。 */
export function readPersistedLocale(): Locale | null {
  const raw = readStored(LANG_STORAGE_KEY);
  if (!raw) return null;
  const normalized = normalizeLocale(raw);
  return SUPPORTED_LOCALES.includes(normalized) ? normalized : null;
}

/** 默认语言：持久化优先，其次跟随浏览器（zh*→中文，否则英文）。 */
export function detectLocale(): Locale {
  return readPersistedLocale() ?? browserLocale();
}

/** 模板插值：`{name}` → params.name；缺参数保留占位（不抛错）。 */
export function interpolate(template: string, params?: Record<string, string | number>): string {
  if (!params) return template;
  return template.replace(/\{(\w+)\}/g, (match, name: string) =>
    Object.prototype.hasOwnProperty.call(params, name) ? String(params[name]) : match,
  );
}

/** 按指定 locale 翻译（缺 key：en → zh-CN 回退 → 返回 key 并 console.warn）。 */
export function tFor(
  locale: Locale,
  key: MessageKey,
  params?: Record<string, string | number>,
): string {
  const primary = MESSAGES[locale]?.[key];
  if (typeof primary === 'string') return interpolate(primary, params);
  const fallback = zhCN[key];
  if (typeof fallback === 'string') {
    if (typeof console !== 'undefined') console.warn(`[i18n] missing "${key}" for ${locale}`);
    return interpolate(fallback, params);
  }
  if (typeof console !== 'undefined') console.warn(`[i18n] unknown key "${key}"`);
  return String(key);
}

let currentLocale: Locale = 'zh-CN';

export function getCurrentLocale(): Locale {
  return currentLocale;
}

/** 更新模块级当前语言 + `<html lang>`（不触发 React；组件订阅由 I18nProvider 负责）。 */
export function setCurrentLocale(locale: Locale): void {
  currentLocale = SUPPORTED_LOCALES.includes(locale) ? locale : 'en';
  if (typeof document !== 'undefined') {
    document.documentElement.lang = currentLocale;
  }
}

/** 启动时初始化：读偏好/浏览器 → 设当前语言 + html lang。 */
export function initLocale(): Locale {
  const locale = detectLocale();
  setCurrentLocale(locale);
  return locale;
}

/** 持久化语言偏好（localStorage → sessionStorage → 内存）。 */
export function persistLocale(locale: Locale): void {
  writeStored(LANG_STORAGE_KEY, locale);
}

/** 模块级翻译（非组件/旧 helper 使用；组件请用 useI18n().t 以便语言切换时重渲染）。 */
export function t(key: MessageKey, params?: Record<string, string | number>): string {
  return tFor(currentLocale, key, params);
}
