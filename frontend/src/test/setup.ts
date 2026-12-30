import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach } from 'vitest';

// 未启用 vitest globals，RTL 不会自动 cleanup，这里手动注册。
afterEach(() => {
  cleanup();
});
