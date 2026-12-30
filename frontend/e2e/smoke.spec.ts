import { expect, test } from '@playwright/test';

// F1 冒烟：不连接任何后端（未登录路径不触发 API 请求），验证静态构建产物可打开、路由守卫可用（设计 §10 F0/F1）。
test.describe('F1 冒烟', () => {
  test('登录页可打开（邮箱/密码/登录按钮/去注册）', async ({ page }) => {
    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1, name: '登录' })).toBeVisible();
    await expect(page.getByLabel('邮箱')).toBeVisible();
    await expect(page.getByLabel('密码')).toBeVisible();
    await expect(page.getByRole('button', { name: '登录' })).toBeVisible();
    await expect(page.getByRole('link', { name: '没有账号？去注册' })).toBeVisible();
  });

  test('未登录访问工作区路由 → 跳登录并带 next', async ({ page }) => {
    await page.goto('/w/demo-workspace/campaigns');
    await expect(page).toHaveURL(/\/login\?next=%2Fw%2Fdemo-workspace%2Fcampaigns$/);
    await expect(page.getByRole('heading', { level: 1, name: '登录' })).toBeVisible();
  });

  test('未知路由显示 404，/forbidden 显示 403', async ({ page }) => {
    await page.goto('/this-route-does-not-exist');
    await expect(page.getByRole('heading', { level: 1, name: '页面不存在' })).toBeVisible();
    await expect(page.getByText('404', { exact: true })).toBeVisible();

    await page.goto('/forbidden');
    await expect(page.getByRole('heading', { level: 1, name: '无权限访问' })).toBeVisible();
    await expect(page.getByText('403', { exact: true })).toBeVisible();
  });
});
