import { expect, test } from '@playwright/test';

// F0 冒烟：不连接任何后端，只验证静态构建产物可打开、路由骨架可到达（设计 §10 F0）。
test.describe('F0 冒烟', () => {
  test('登录占位页可打开', async ({ page }) => {
    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1, name: '登录' })).toBeVisible();
    await expect(page.getByText('F0 前端基础设施骨架')).toBeVisible();
  });

  test('未知路由显示 404，/forbidden 显示 403', async ({ page }) => {
    await page.goto('/this-route-does-not-exist');
    await expect(page.getByRole('heading', { level: 1, name: '页面不存在' })).toBeVisible();
    await expect(page.getByText('404', { exact: true })).toBeVisible();

    await page.goto('/forbidden');
    await expect(page.getByRole('heading', { level: 1, name: '无权限访问' })).toBeVisible();
    await expect(page.getByText('403', { exact: true })).toBeVisible();
  });

  test('工作区外壳路由可打开（F0 布局骨架）', async ({ page }) => {
    await page.goto('/w/demo-workspace');
    await expect(
      page.getByRole('heading', { level: 1, name: '工作区控制台（占位）' }),
    ).toBeVisible();
    await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible();
  });
});
