import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterAll, afterEach, beforeAll } from 'vitest';
import { resetAffiliateStore } from './msw/affiliate-handlers';
import { resetCampaignStore } from './msw/campaign-handlers';
import { server } from './msw/server';

// 契约测试：MSW 拦截 fetch（仅测试环境）；未注册的请求直接报错，避免用例悄悄打到真实网络。
// 并发/负载下 findBy/watchFor 默认 1s 容易 flake（20:11 一次 account-detail 标题等待未见）；统一放宽到 3s。
configure({ asyncUtilTimeout: 3000 });

beforeAll(() => {
  server.listen({ onUnhandledRequest: 'error' });
});

afterEach(() => {
  cleanup();
  server.resetHandlers();
  resetAffiliateStore();
  resetCampaignStore();
});

afterAll(() => {
  server.close();
});
