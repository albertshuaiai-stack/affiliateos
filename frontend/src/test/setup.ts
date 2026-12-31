import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach } from 'vitest';
import { setCurrentLocale } from '@/i18n';
import { resetAffiliateStore } from './msw/affiliate-handlers';
import { resetAnalyticsStore } from './msw/analytics-handlers';
import { resetCampaignStore } from './msw/campaign-handlers';
import { resetTrackingStore } from './msw/tracking-handlers';
import { resetSettingsStore } from './msw/settings-handlers';
import { server } from './msw/server';

// 契约测试：MSW 拦截 fetch（仅测试环境）；未注册的请求直接报错，避免用例悄悄打到真实网络。
// 并发/负载下 findBy/watchFor 默认 1s 容易 flake（20:11 account-detail 标题；22:5x 多页首屏在负载下 >3s）；
// 统一放宽到 5s（testTimeout 15s）。
configure({ asyncUtilTimeout: 5000 });

beforeAll(() => {
  server.listen({ onUnhandledRequest: 'error' });
});

// i18n：既有用例默认断言中文（jsdom 的 navigator.language = en-US）→ 每个用例前置中文偏好；
// 时区默认「自动」（清掉 ao.tz）；i18n/时区用例自行覆盖（localStorage / setLocale / context）。
beforeEach(() => {
  // 部分用例用 `// @vitest-environment node`（无 window）；仅 jsdom 环境写偏好
  if (typeof window !== 'undefined') {
    window.localStorage.setItem('ao.lang', 'zh-CN');
    window.localStorage.removeItem('ao.tz');
  }
  setCurrentLocale('zh-CN');
});

afterEach(() => {
  cleanup();
  server.resetHandlers();
  resetAffiliateStore();
  resetCampaignStore();
  resetTrackingStore();
  resetSettingsStore();
  resetAnalyticsStore();
});

afterAll(() => {
  server.close();
});
