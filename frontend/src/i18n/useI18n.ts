import { createContext, useContext } from 'react';
import {
  getCurrentLocale,
  persistLocale,
  setCurrentLocale,
  tFor,
  type Locale,
  type MessageKey,
} from './index';
import {
  browserTimeZone,
  getTimeZoneOverride,
  setTimeZoneOverride as writeTimeZoneOverride,
} from './timezone';

export interface I18nContextValue {
  locale: Locale;
  setLocale: (locale: Locale) => void;
  /** 当前语言翻译（模板 `{param}` 插值）；缺 key 回退 zh-CN 再回退 key。 */
  t: (key: MessageKey, params?: Record<string, string | number>) => string;
  /** 当前生效的显示时区（手动覆盖 > 浏览器 IANA）。 */
  timeZone: string;
  /** 浏览器 IANA 时区（自动基准）。 */
  browserTz: string;
  /** 手动覆盖（null = 自动）。 */
  timeZoneOverride: string | null;
  /** 设置手动覆盖（null = 恢复自动）；非法 IANA 回退自动；持久化到 ao.tz。 */
  setTimeZoneOverride: (value: string | null) => void;
}

/** I18nProvider 提供；无 Provider 时 useI18n 走模块级回退（单元测试/单独渲染组件）。 */
export const I18nContext = createContext<I18nContextValue | null>(null);

function fallbackValue(): I18nContextValue {
  const locale = getCurrentLocale();
  const browser = browserTimeZone();
  const override = getTimeZoneOverride();
  return {
    locale,
    setLocale: (next) => {
      setCurrentLocale(next);
      persistLocale(next);
    },
    t: (key, params) => tFor(locale, key, params),
    timeZone: override ?? browser,
    browserTz: browser,
    timeZoneOverride: override,
    setTimeZoneOverride: (value) => {
      writeTimeZoneOverride(value);
    },
  };
}

/** 组件内使用：订阅语言/时区变化（语言切换即时重渲染；不失效 queryClient）。 */
export function useI18n(): I18nContextValue {
  const context = useContext(I18nContext);
  return context ?? fallbackValue();
}

/** 只要翻译函数时使用（等价 useI18n().t）。 */
export function useT(): (key: MessageKey, params?: Record<string, string | number>) => string {
  return useI18n().t;
}
