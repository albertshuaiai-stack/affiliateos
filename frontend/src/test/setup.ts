import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterAll, afterEach, beforeAll } from 'vitest';
import { resetAffiliateStore } from './msw/affiliate-handlers';
import { server } from './msw/server';

// 契约测试：MSW 拦截 fetch（仅测试环境）；未注册的请求直接报错，避免用例悄悄打到真实网络。
beforeAll(() => {
  server.listen({ onUnhandledRequest: 'error' });
});

afterEach(() => {
  cleanup();
  server.resetHandlers();
  resetAffiliateStore();
});

afterAll(() => {
  server.close();
});
