import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import {
  LANG_STORAGE_KEY,
  SUPPORTED_LOCALES,
  detectLocale,
  normalizeLocale,
  persistLocale,
  setCurrentLocale,
  tFor,
  type Locale,
  type MessageKey,
} from './index';
import { I18nContext, type I18nContextValue } from './useI18n';
import {
  TZ_STORAGE_KEY,
  browserTimeZone,
  getTimeZoneOverride,
  readTimeZoneOverride,
  setTimeZoneOverride as writeTimeZoneOverride,
} from './timezone';

/** 语言/显示时区 Provider（locale 切换即时生效、不刷新、不失效 queryClient；storage 跨标签同步）。 */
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
