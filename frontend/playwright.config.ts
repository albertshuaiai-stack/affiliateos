import { defineConfig, devices } from '@playwright/test';

// F0：Playwright 基础环境 + 冒烟测试。
// E2E 只跑本地构建产物（vite preview），不连接真实后端；测试 mock 仅测试环境（设计 P1-5）。
// 浏览器依赖：首次需 `npx playwright install chromium`（WSL 里可能还需系统库，见 README）。
export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: 'http://127.0.0.1:4173',
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
    // i18n（v1.4）：既有 E2E 断言中文界面 → 默认浏览器语言 zh-CN（英文默认/切换用例在 i18n.spec 内 test.use({ locale: 'en-US' })）
    locale: 'zh-CN',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: {
    command: 'npm run preview -- --port 4173 --strictPort',
    url: 'http://127.0.0.1:4173',
    reuseExistingServer: !process.env.CI,
    timeout: 60_000,
  },
});
