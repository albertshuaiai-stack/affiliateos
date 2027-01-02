import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen } from '@testing-library/react';
import { problemMessage } from '@/api/problem';
import { translateValidationMessage } from './validate';
import {
  formatDateTime,
  formatDateTimeWithZone,
  formatNumber,
  formatRelativeTime,
} from '@/lib/format';
import {
  anomalyRuleLabel,
  anomalyStatusLabel,
  attributionLevelLabel,
  dataStateLabel,
  flagLabel,
  metricCodeLabel,
  resourceTypeLabel,
  roleLabel,
  severityLabel,
  statusLabel,
} from '@/lib/statusLabels';
import { en } from './en';
import { zhCN, type MessageKey } from './zh-CN';
import {
  LANG_STORAGE_KEY,
  detectLocale,
  normalizeLocale,
  persistLocale,
  readPersistedLocale,
  setCurrentLocale,
  tFor,
} from './index';
import { errorMessages, errorMessagesEn } from './errorMessages';
import { I18nProvider } from './I18nProvider';
import { useI18n } from './useI18n';
import {
  TZ_STORAGE_KEY,
  browserTimeZone,
  getDisplayTimeZone,
  readTimeZoneOverride,
  setTimeZoneOverride,
  timeZoneBadge,
} from './timezone';

function setBrowserLanguage(language: string, languages: string[]): void {
  Object.defineProperty(window.navigator, 'language', { value: language, configurable: true });
  Object.defineProperty(window.navigator, 'languages', { value: languages, configurable: true });
}

afterEach(() => {
  setBrowserLanguage('en-US', ['en-US', 'en']);
  setCurrentLocale('zh-CN');
  setTimeZoneOverride(null);
  window.localStorage.setItem(LANG_STORAGE_KEY, 'zh-CN');
  window.sessionStorage.removeItem(LANG_STORAGE_KEY);
  window.localStorage.removeItem(TZ_STORAGE_KEY);
  vi.restoreAllMocks();
});

describe('i18n 字典与语言检测（v1.4 §6.6）', () => {
  it('zh-CN 与 en 的 key 集合一致且都非空（含 B1 范围）', () => {
    const zhKeys = Object.keys(zhCN).sort();
    const enKeys = Object.keys(en).sort();
    expect(enKeys).toEqual(zhKeys);
    for (const key of zhKeys) {
      expect(zhCN[key as MessageKey].length).toBeGreaterThan(0);
      expect(en[key as MessageKey].length).toBeGreaterThan(0);
    }
    expect(zhCN['auth.login.title']).toBe('登录');
    expect(en['auth.login.title']).toBe('Sign in');
  });

  it('normalizeLocale：zh* → zh-CN，其余 → en', () => {
    expect(normalizeLocale('zh-CN')).toBe('zh-CN');
    expect(normalizeLocale('zh-TW')).toBe('zh-CN');
    expect(normalizeLocale('zh-HK')).toBe('zh-CN');
    expect(normalizeLocale('zh')).toBe('zh-CN');
    expect(normalizeLocale('en-US')).toBe('en');
    expect(normalizeLocale('ja-JP')).toBe('en');
    expect(normalizeLocale('fr-FR')).toBe('en');
    expect(normalizeLocale(null)).toBe('en');
  });

  it('detectLocale：无偏好跟随浏览器（zh*→中文 / 其他→英文）；有偏好优先', () => {
    window.localStorage.removeItem(LANG_STORAGE_KEY);
    setBrowserLanguage('zh-TW', ['zh-TW', 'zh']);
    expect(detectLocale()).toBe('zh-CN');
    setBrowserLanguage('zh-CN', ['zh-CN']);
    expect(detectLocale()).toBe('zh-CN');
    setBrowserLanguage('fr-FR', ['fr-FR', 'en']);
    expect(detectLocale()).toBe('en');
    setBrowserLanguage('en-US', ['en-US']);
    expect(detectLocale()).toBe('en');

    // 偏好优先（覆盖浏览器）
    window.localStorage.setItem(LANG_STORAGE_KEY, 'en');
    setBrowserLanguage('zh-CN', ['zh-CN']);
    expect(detectLocale()).toBe('en');
    window.localStorage.setItem(LANG_STORAGE_KEY, 'zh-CN');
    setBrowserLanguage('en-US', ['en-US']);
    expect(detectLocale()).toBe('zh-CN');
    // 脏值 → 按归一化处理（非 zh* → en）
    window.localStorage.setItem(LANG_STORAGE_KEY, 'fr');
    expect(detectLocale()).toBe('en');
  });

  it('tFor：模板插值；未知 key 返回 key 并 console.warn；缺 en 回退中文', () => {
    expect(tFor('en', 'pagination.summary', { total: 12, from: 1, to: 10 })).toBe(
      '12 total · Showing 1–10',
    );
    expect(tFor('zh-CN', 'pagination.summary', { total: 12, from: 1, to: 10 })).toBe(
      '共 12 条 · 第 1–10 条',
    );
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
    expect(tFor('en', 'no.such.key' as MessageKey)).toBe('no.such.key');
    expect(warn).toHaveBeenCalled();
  });

  it('setCurrentLocale 同步 <html lang>', () => {
    setCurrentLocale('en');
    expect(document.documentElement.lang).toBe('en');
    setCurrentLocale('zh-CN');
    expect(document.documentElement.lang).toBe('zh-CN');
  });
});

describe('状态/标签双语（词典 v1.2 分表；rule ≠ flag）', () => {
  it('普通状态/角色/dataState/flags/异常枚举 中英正确且分表', () => {
    expect(statusLabel('ACTIVE', 'zh-CN')).toBe('启用中');
    expect(statusLabel('ACTIVE', 'en')).toBe('Active');
    expect(statusLabel('UNKNOWN', 'zh-CN')).toBe('未知');
    expect(statusLabel('UNKNOWN', 'en')).toBe('Unknown');
    expect(statusLabel('SOMETHING_NEW', 'en')).toBe('SOMETHING_NEW');

    expect(roleLabel('OWNER', 'zh-CN')).toBe('所有者');
    expect(roleLabel('OWNER', 'en')).toBe('Owner');

    expect(dataStateLabel('FINAL', 'zh-CN')).toBe('最终');
    expect(dataStateLabel('PROVISIONAL', 'en')).toBe('Provisional');
    expect(dataStateLabel('PARTIAL', 'zh-CN')).toBe('部分');
    expect(dataStateLabel('UNKNOWN', 'en')).toBe('Unknown');

    expect(flagLabel('FX_MISSING', 'zh-CN')).toBe('汇率缺失');
    expect(flagLabel('FX_MISSING', 'en')).toBe('Missing FX rate');
    expect(flagLabel('MULTI_CURRENCY', 'en')).toBe('Multiple currencies');
    expect(flagLabel('UNMATCHED_EXCLUDED', 'zh-CN')).toBe('含未归因转化（已排除）');
    // 词典 v1.15：flags 新 2 + attribution_level 独立分表
    expect(flagLabel('MISSING_ORDER_AMOUNT', 'zh-CN')).toBe('订单金额缺失（待定价）');
    expect(flagLabel('MISSING_ORDER_AMOUNT', 'en')).toBe('Order amount missing (pending pricing)');
    expect(flagLabel('AMOUNT_UNAVAILABLE', 'zh-CN')).toBe('金额不可得（待定价）');
    expect(flagLabel('AMOUNT_UNAVAILABLE', 'en')).toBe('Amount unavailable (pending pricing)');
    expect(attributionLevelLabel('CLICK', 'zh-CN')).toBe('点击级');
    expect(attributionLevelLabel('CLICK', 'en')).toBe('Click');
    expect(attributionLevelLabel('CAMPAIGN', 'zh-CN')).toBe('Campaign 级');
    expect(attributionLevelLabel('CAMPAIGN', 'en')).toBe('Campaign');
    expect(attributionLevelLabel('UNMATCHED', 'zh-CN')).toBe('未匹配');
    expect(attributionLevelLabel('UNMATCHED', 'en')).toBe('Unmatched');
    expect(flagLabel('CLICK', 'en')).toBe('CLICK'); // 归因级别不是 flag（分表）
    expect(attributionLevelLabel('FX_MISSING', 'en')).toBe('FX_MISSING'); // 也不是 flags

    // 异常规则（分表）：MISSING_FX ≠ flag FX_MISSING（中文同「汇率缺失」，英文不同）
    expect(anomalyRuleLabel('MISSING_FX', 'zh-CN')).toBe('汇率缺失');
    expect(anomalyRuleLabel('MISSING_FX', 'en')).toBe('Missing FX');
    expect(anomalyRuleLabel('STALE_SOURCE', 'zh-CN')).toBe('数据陈旧');
    expect(anomalyRuleLabel('STALE_SOURCE', 'en')).toBe('Stale source');
    expect(flagLabel('MISSING_FX', 'en')).toBe('MISSING_FX'); // 不是 flag：不回退混用
    expect(anomalyRuleLabel('FX_MISSING', 'zh-CN')).toBe('FX_MISSING'); // 不是 rule

    expect(anomalyStatusLabel('OPEN', 'zh-CN')).toBe('待确认');
    expect(anomalyStatusLabel('OPEN', 'en')).toBe('Open');
    expect(anomalyStatusLabel('ACKNOWLEDGED', 'en')).toBe('Acknowledged');
    expect(severityLabel('HIGH', 'zh-CN')).toBe('高');
    expect(severityLabel('MEDIUM', 'en')).toBe('Medium');
    expect(metricCodeLabel('commission_approved', 'zh-CN')).toBe('已批准佣金');
    expect(metricCodeLabel('cost_amount', 'en')).toBe('Spend');
    expect(resourceTypeLabel('ANALYTICS_ANOMALY', 'zh-CN')).toBe('异常');
    expect(resourceTypeLabel('ANALYTICS_ANOMALY', 'en')).toBe('Anomaly');
  });
});

describe('错误文案双语（error code = key；英文不用后端中文 detail）', () => {
  it('已知 code 中英；en 未知 code 用通用文案（不用中文 detail）；zh 保持 detail 兜底', () => {
    expect(problemMessage('INVALID_CREDENTIALS', 401, undefined, 'zh-CN')).toBe('邮箱或密码错误');
    expect(problemMessage('INVALID_CREDENTIALS', 401, undefined, 'en')).toBe(
      'Invalid email or password.',
    );
    expect(problemMessage('LAST_OWNER_PROTECTION', 409, undefined, 'en')).toBe(
      'At least one Owner must remain.',
    );
    expect(problemMessage('UNAUTHENTICATED', 401, undefined, 'en')).toBe(
      'Your session has expired. Please sign in again.',
    );
    expect(problemMessage('SOME_NEW_CODE', 400, '名称不能为空', 'en')).toBe(
      'Invalid request. Please check and try again.',
    );
    expect(problemMessage('SOME_NEW_CODE', 400, '名称不能为空', 'zh-CN')).toBe('名称不能为空');
    expect(problemMessage(undefined, 503, 'db down', 'en')).toBe(
      'Service temporarily unavailable. Please try again later.',
    );
    expect(problemMessage('NETWORK_ERROR', 0, undefined, 'en')).toBe(
      'Network error. Check your connection and try again.',
    );
  });
});

describe('Intl 格式化 + 时区自动/手动覆盖（v1.4 §6.7）', () => {
  it('formatDateTime：显示时区决定时间戳（UTC → Asia/Shanghai 跨日；UTC 原样）；locale 不影响数值格式', () => {
    const iso = '2026-12-30T23:53:30Z';
    expect(formatDateTime(iso, { locale: 'zh-CN', timeZone: 'Asia/Shanghai' })).toBe(
      '2026-12-31 07:53:30',
    );
    expect(formatDateTime(iso, { locale: 'en', timeZone: 'UTC' })).toBe('2026-12-30 23:53:30');
    expect(formatDateTime(iso, { locale: 'en', timeZone: 'America/Los_Angeles' })).toBe(
      '2026-12-30 15:53:30',
    );
    expect(formatDateTime(null, { locale: 'en', timeZone: 'UTC' })).toBe('—');
    expect(formatDateTimeWithZone(iso, { locale: 'en', timeZone: 'Asia/Shanghai' })).toContain(
      '2026-12-31 07:53:30',
    );
    expect(formatDateTimeWithZone(iso, { locale: 'en', timeZone: 'Asia/Shanghai' })).toContain(
      'UTC+8',
    );
    // LocalDate 不转：字符串原样（不由本函数处理）
    expect(formatNumber(1234, 'en')).toBe('1,234');
    expect(
      formatRelativeTime('2026-12-31T10:00:00Z', {
        locale: 'en',
        now: Date.parse('2026-12-31T10:03:00Z'),
      }),
    ).toContain('3 minutes');
  });

  it('时区存储：默认自动=浏览器；手动覆盖持久化（ao.tz）；非法值回退自动；DST 由 Intl 处理', () => {
    window.localStorage.removeItem(TZ_STORAGE_KEY);
    expect(readTimeZoneOverride()).toBeNull();
    expect(getDisplayTimeZone()).toBe(browserTimeZone());

    expect(setTimeZoneOverride('Asia/Shanghai')).toBe('Asia/Shanghai');
    expect(window.localStorage.getItem(TZ_STORAGE_KEY)).toBe('Asia/Shanghai');
    expect(getDisplayTimeZone()).toBe('Asia/Shanghai');

    // 非法 IANA → 回退自动（写 AUTO）
    expect(setTimeZoneOverride('Not/AZone')).toBeNull();
    expect(window.localStorage.getItem(TZ_STORAGE_KEY)).toBe('AUTO');
    expect(readTimeZoneOverride()).toBeNull();

    // DST：纽约 7 月 EDT(-4) / 1 月 EST(-5) 由 Intl 自动处理
    setTimeZoneOverride('America/New_York');
    expect(formatDateTime('2026-07-01T12:00:00Z', { locale: 'en' })).toBe('2026-07-01 08:00:00');
    expect(formatDateTime('2026-01-15T12:00:00Z', { locale: 'en' })).toBe('2026-01-15 07:00:00');

    // 徽标：偏移 + IANA
    const badge = timeZoneBadge('Asia/Shanghai', 'en');
    expect(badge).toContain('UTC+08:00');
    expect(badge).toContain('Asia/Shanghai');
    setTimeZoneOverride(null);
  });
});

function LocaleProbe() {
  const { locale, setLocale, t } = useI18n();
  const [title, setTitle] = useState(t('nav.home'));
  return (
    <div>
      <span data-testid="title">{title}</span>
      <span data-testid="locale">{locale}</span>
      <button type="button" onClick={() => setLocale('en')}>
        to-en
      </button>
      <button type="button" onClick={() => setLocale('zh-CN')}>
        to-zh
      </button>
      <button type="button" onClick={() => setTitle(t('nav.home'))}>
        refresh-title
      </button>
    </div>
  );
}

describe('I18nProvider：即时切换、持久化、跨标签、html lang', () => {
  it('setLocale 即时生效（不刷新）+ 写 ao.lang + html lang；storage 事件跨标签同步', async () => {
    window.localStorage.setItem(LANG_STORAGE_KEY, 'zh-CN');
    render(
      <I18nProvider>
        <LocaleProbe />
      </I18nProvider>,
    );
    expect(screen.getByTestId('title').textContent).toBe('首页');
    expect(screen.getByTestId('locale').textContent).toBe('zh-CN');

    fireEvent.click(screen.getByRole('button', { name: 'to-en' }));
    expect(screen.getByTestId('locale').textContent).toBe('en');
    expect(window.localStorage.getItem(LANG_STORAGE_KEY)).toBe('en');
    expect(document.documentElement.lang).toBe('en');

    // 另一个标签改了语言 → storage 事件同步
    window.localStorage.setItem(LANG_STORAGE_KEY, 'zh-CN');
    act(() => {
      window.dispatchEvent(
        new StorageEvent('storage', { key: LANG_STORAGE_KEY, newValue: 'zh-CN' }),
      );
    });
    expect(screen.getByTestId('locale').textContent).toBe('zh-CN');
    expect(document.documentElement.lang).toBe('zh-CN');
  });

  it('默认语言跟随浏览器（无 ao.lang）：zh-TW → 中文；fr-FR → 英文', () => {
    window.localStorage.removeItem(LANG_STORAGE_KEY);
    setBrowserLanguage('zh-TW', ['zh-TW']);
    const first = render(
      <I18nProvider>
        <LocaleProbe />
      </I18nProvider>,
    );
    expect(screen.getByTestId('locale').textContent).toBe('zh-CN');
    first.unmount();

    window.localStorage.removeItem(LANG_STORAGE_KEY);
    setBrowserLanguage('fr-FR', ['fr-FR']);
    render(
      <I18nProvider>
        <LocaleProbe />
      </I18nProvider>,
    );
    expect(screen.getByTestId('locale').textContent).toBe('en');
  });
});

describe('P2 加固：ao.lang 双源一致 / 语言检测边界 / 错误表对账', () => {
  it('localStorage 写成功后清掉 session 残留；读取优先 local（清掉 local 不回落陈旧 session）', () => {
    window.sessionStorage.setItem(LANG_STORAGE_KEY, 'zh-CN');
    persistLocale('en');
    expect(window.localStorage.getItem(LANG_STORAGE_KEY)).toBe('en');
    expect(window.sessionStorage.getItem(LANG_STORAGE_KEY)).toBeNull();
    window.localStorage.removeItem(LANG_STORAGE_KEY);
    setBrowserLanguage('en-US', ['en-US']);
    expect(detectLocale()).toBe('en');
    expect(readPersistedLocale()).toBeNull();

    // localStorage 不可用 → 落 sessionStorage；读回一致
    const original = Storage.prototype.setItem;
    const spy = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(function (
      this: Storage,
      key: string,
      value: string,
    ) {
      if (this === window.localStorage) throw new Error('quota');
      original.call(this, key, value);
    });
    window.localStorage.removeItem(LANG_STORAGE_KEY);
    window.sessionStorage.removeItem(LANG_STORAGE_KEY);
    persistLocale('zh-CN');
    spy.mockRestore();
    expect(window.localStorage.getItem(LANG_STORAGE_KEY)).toBeNull();
    expect(window.sessionStorage.getItem(LANG_STORAGE_KEY)).toBe('zh-CN');
    expect(readPersistedLocale()).toBe('zh-CN');
  });

  it('语言检测边界：languages 空数组 → 回退 language；und/非法 → en；zh-HK/zh-TW → zh-CN', () => {
    window.localStorage.removeItem(LANG_STORAGE_KEY);
    window.sessionStorage.removeItem(LANG_STORAGE_KEY);
    setBrowserLanguage('zh-TW', []);
    expect(detectLocale()).toBe('zh-CN');
    setBrowserLanguage('und', ['und']);
    expect(detectLocale()).toBe('en');
    setBrowserLanguage('', ['']);
    expect(detectLocale()).toBe('en');
    setBrowserLanguage('zh-HK', ['zh-HK', 'en']);
    expect(detectLocale()).toBe('zh-CN');
    // languages 缺失/undefined → 回退 navigator.language
    Object.defineProperty(window.navigator, 'languages', {
      value: undefined,
      configurable: true,
    });
    setBrowserLanguage('zh-CN', ['zh-CN']);
    Object.defineProperty(window.navigator, 'languages', {
      value: undefined,
      configurable: true,
    });
    expect(detectLocale()).toBe('zh-CN');
  });

  it('错误表 zh/en key 完全一致；含 4.10 analytics code；en 未知 code 不显示中文 detail', () => {
    expect(Object.keys(errorMessagesEn).sort()).toEqual(Object.keys(errorMessages).sort());
    for (const code of [
      'INVALID_ANALYTICS_REQUEST',
      'INVALID_ANALYTICS_STATE',
      'ANALYTICS_REFRESH_IN_PROGRESS',
      'ANALYTICS_EXPORT_QUOTA_EXCEEDED',
      'ANALYTICS_EXPORT_NOT_READY',
      'ANALYTICS_EXPORT_FAILED',
      'ANALYTICS_EXPORT_EXPIRED',
      'ANALYTICS_EXPORT_NOT_FOUND',
      'ANALYTICS_ANOMALY_NOT_FOUND',
      'NETWORK_ERROR',
    ]) {
      expect(typeof errorMessages[code]).toBe('string');
      expect(typeof errorMessagesEn[code]).toBe('string');
    }
    expect(problemMessage('ANALYTICS_EXPORT_QUOTA_EXCEEDED', 429, undefined, 'en')).toBe(
      'Export quota or concurrency limit exceeded. Please try again later.',
    );
    expect(problemMessage('ANALYTICS_EXPORT_QUOTA_EXCEEDED', 429, undefined, 'zh-CN')).toBe(
      '导出配额或并发超限，请稍后再试',
    );
    expect(problemMessage('ANALYTICS_ANOMALY_NOT_FOUND', 404, undefined, 'en')).toBe(
      'Anomaly not found or you no longer have access.',
    );
  });
});

describe('校验消息本地化（resolver 层；zh 原样）', () => {
  it('精确表与模板规则（en）；zh 返回原值；未匹配原样返回', () => {
    setCurrentLocale('en');
    expect(translateValidationMessage('请输入邮箱')).toBe('Enter your email');
    expect(translateValidationMessage('账号名称 最多 120 个字符')).toBe(
      'Account name can be at most 120 characters',
    );
    expect(translateValidationMessage('请输入账号名称')).toBe('Enter the account name');
    expect(translateValidationMessage('请输入 Campaign 名称')).toBe('Enter the Campaign name');
    expect(translateValidationMessage('阶梯必须连续且不重叠（起始金额应等于上一档结束金额）')).toBe(
      'Tiers must be contiguous and non-overlapping (the from amount must equal the previous tier end amount)',
    );
    expect(translateValidationMessage('Target Type 不是 NONE 时 Target Value 必填')).toBe(
      'Target Value is required unless Target Type is NONE',
    );
    setCurrentLocale('zh-CN');
    expect(translateValidationMessage('请输入邮箱')).toBe('请输入邮箱');
    setCurrentLocale('en');
    expect(translateValidationMessage('未知消息 xyz')).toBe('未知消息 xyz');
  });
});
