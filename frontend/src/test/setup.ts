import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterAll, afterEach, beforeAll } from 'vitest';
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
