import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import {
  LANG_STORAGE_KEY,
  SUPPORTED_LOCALES,
  detectLocale,
  getCurrentLocale,
  normalizeLocale,
  persistLocale,
  setCurrentLocale,
  tFor,
  type Locale,
  type MessageKey,
} from './index';
import {
  TZ_STORAGE_KEY,
  browserTimeZone,
  getTimeZoneOverride,
  readTimeZoneOverride,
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

const I18nContext = createContext<I18nContextValue | null>(null);

/** 无 Provider 时的回退（单元测试里单独渲染组件）；用模块级当前语言。 */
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

export function I18nProvider({ children }: { children: ReactNode }) {
  const [locale, setLocaleState] = useState<Locale>(() => {
    const initial = detectLocale();
    setCurrentLocale(initial);
    return initial;
  });
  const [browserTz] = useState<string>(() => browserTimeZone());
  const [overrideTz, setOverrideTz] = useState<string | null>(() => getTimeZoneOverride());

  useEffect(() => {
    setCurrentLocale(locale);
  }, [locale]);

  const setLocale = useCallback((next: Locale) => {
    const normalized = SUPPORTED_LOCALES.includes(next) ? next : normalizeLocale(next);
    setLocaleState(normalized);
    setCurrentLocale(normalized);
    persistLocale(normalized);
  }, []);

  const setTimeZoneOverride = useCallback((value: string | null) => {
    const next = writeTimeZoneOverride(value);
    setOverrideTz(next);
  }, []);

  // 跨标签同步（设计 §6.6/§6.7）：storage 事件；不强制重取数据
  useEffect(() => {
    const onStorage = (event: StorageEvent) => {
      if (event.key === LANG_STORAGE_KEY && event.newValue) {
        const next = normalizeLocale(event.newValue);
        setLocaleState(next);
        setCurrentLocale(next);
      }
      if (event.key === TZ_STORAGE_KEY) {
        setOverrideTz(readTimeZoneOverride());
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, []);

  const t = useCallback(
    (key: MessageKey, params?: Record<string, string | number>) => tFor(locale, key, params),
    [locale],
  );

  const value = useMemo<I18nContextValue>(
    () => ({
      locale,
      setLocale,
      t,
      timeZone: overrideTz ?? browserTz,
      browserTz,
      timeZoneOverride: overrideTz,
      setTimeZoneOverride,
    }),
    [locale, setLocale, t, browserTz, overrideTz, setTimeZoneOverride],
  );

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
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
