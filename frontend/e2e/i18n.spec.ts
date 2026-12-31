import { expect, test, type Page } from '@playwright/test';

/**
 * i18n + 时区自动 E2E（设计 16 v1.4 §6.6/§6.7；小稽 2026-12-31）：
 * ① en-US 浏览器 → 默认英文；顶栏切中文/切回英文（即时、html lang、ao.lang 持久化、刷新保持）；
 * ② America/Los_Angeles 浏览器 → 顶栏时区徽标显示浏览器时区；手动覆盖 Asia/Shanghai 持久化；恢复自动。
 * page.route mock 仅测试进程内。
 */
const OWNER_PERMISSIONS = [
  'workspace:read',
  'workspace:update',
  'members:read',
  'members:invite',
  'members:manage',
  'roles:read',
  'roles:manage',
  'audit:read',
  'affiliate:read',
  'affiliate:manage',
  'affiliate:credentials_manage',
  'campaigns:read',
  'campaigns:manage',
  'tracking:read',
  'tracking:manage',
  'analytics:read',
  'analytics:export',
  'analytics:manage',
];
const WORKSPACES = [
  { id: 'ws-1', name: 'Acme', slug: 'acme', status: 'ACTIVE' },
  { id: 'ws-2', name: 'Beta', slug: 'beta', status: 'ACTIVE' },
];

async function mockApi(page: Page): Promise<void> {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    const method = request.method();
    const json = (body: unknown, status = 200) =>
      route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    const authed = (request.headers()['authorization'] ?? '') === 'Bearer access-1';
    if (method === 'POST' && path === '/api/v1/auth/login') {
      return json({
        userId: 'user-1',
        email: 'owner@example.com',
        accessToken: 'access-1',
        tokenType: 'Bearer',
        expiresIn: 900,
        refreshToken: 'refresh-1',
        refreshExpiresIn: 2_592_000,
      });
    }
    if (method === 'POST' && path === '/api/v1/auth/refresh') {
      return json({
        accessToken: 'access-1',
        tokenType: 'Bearer',
        expiresIn: 900,
        refreshToken: 'refresh-1',
        refreshExpiresIn: 2_592_000,
      });
    }
    if (method === 'POST' && path === '/api/v1/auth/logout') {
      return route.fulfill({ status: 204 });
    }
    if (method === 'GET' && path === '/api/v1/auth/me') {
      return authed
        ? json({
            userId: 'user-1',
            email: 'owner@example.com',
            tokenType: 'Bearer',
            authenticated: true,
          })
        : json({ status: 401, title: 'Unauthorized', code: 'UNAUTHENTICATED' }, 401);
    }
    if (method === 'GET' && path === '/api/v1/workspaces') {
      return authed ? json(WORKSPACES) : json({ status: 401, title: 'Unauthorized' }, 401);
    }
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/me') {
      return authed
        ? json({
            workspaceId: 'ws-1',
            membershipStatus: 'ACTIVE',
            roleCodes: ['OWNER'],
            permissions: OWNER_PERMISSIONS,
          })
        : json({ status: 401, title: 'Unauthorized' }, 401);
    }
    return json({ status: 404, title: 'Not Found', code: 'NOT_FOUND' }, 404);
  });
}

async function loginAsOwner(page: Page): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('Email').fill('owner@example.com');
  await page.getByLabel('Password').fill('Password123!');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/choose-workspace$/);
}

test.describe('i18n 中英切换（默认跟随浏览器 en-US → 英文）', () => {
  test.use({ locale: 'en-US' });

  test('默认英文；顶栏切中文/切回英文即时生效、html lang 与 ao.lang 持久化、刷新保持', async ({
    page,
  }) => {
    await mockApi(page);
    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    expect(await page.evaluate(() => localStorage.getItem('ao.lang'))).toBeNull();

    await loginAsOwner(page);
    await expect(page.getByRole('heading', { name: 'Choose a workspace' })).toBeVisible();
    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);

    await page.goto('/w/ws-1/settings/profile');
    await expect(page.getByRole('heading', { name: 'Profile' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Preferences' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Home' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Settings' })).toBeVisible();
    await expect(
      page.locator('header').getByRole('group', { name: 'Change language' }),
    ).toBeVisible();

    // 顶栏切中文（不刷新即时生效）
    await page.locator('header').getByRole('button', { name: '中文' }).click();
    await expect(page.getByRole('heading', { name: '我的资料' })).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN');
    expect(await page.evaluate(() => localStorage.getItem('ao.lang'))).toBe('zh-CN');
    await expect(page.getByRole('link', { name: '首页' })).toBeVisible();
    await expect(page.getByRole('link', { name: '设置' })).toBeVisible();

    // 刷新后保持中文（持久化）
    await page.reload();
    await expect(page.getByRole('heading', { name: '我的资料' })).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'zh-CN');

    // 切回 English
    await page.locator('header').getByRole('button', { name: 'English' }).click();
    await expect(page.getByRole('heading', { name: 'Profile' })).toBeVisible();
    expect(await page.evaluate(() => localStorage.getItem('ao.lang'))).toBe('en');
  });
});

test.describe('时区自动/手动覆盖（浏览器 America/Los_Angeles）', () => {
  test.use({ locale: 'en-US', timezoneId: 'America/Los_Angeles' });

  test('顶栏徽标显示浏览器时区；手动覆盖 Asia/Shanghai 持久化；恢复自动', async ({ page }) => {
    await mockApi(page);
    await loginAsOwner(page);
    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);
    await page.goto('/w/ws-1/settings/profile');
    await expect(page.getByRole('heading', { name: 'Profile' })).toBeVisible();

    const tzButton = page.locator('header button[title="Change display time zone"]');
    await expect(tzButton).toContainText('UTC-08:00');
    await expect(tzButton).toContainText('America/Los_Angeles');

    // 手动覆盖（自动 → Asia/Shanghai）
    await tzButton.click();
    const dialog = page.getByRole('dialog');
    await dialog.locator('#shell-timezone-select').selectOption('Asia/Shanghai');
    await dialog.getByRole('button', { name: 'Save' }).click();
    await expect(tzButton).toContainText('UTC+08:00');
    await expect(tzButton).toContainText('Asia/Shanghai');
    expect(await page.evaluate(() => localStorage.getItem('ao.tz'))).toBe('Asia/Shanghai');

    // 刷新后保持覆盖
    await page.reload();
    const tzAfterReload = page.locator('header button[title="Change display time zone"]');
    await expect(tzAfterReload).toContainText('Asia/Shanghai');
    await expect(tzAfterReload).toContainText('UTC+08:00');

    // 恢复自动（Profile 偏好卡）
    await page.getByRole('button', { name: 'Use automatic' }).click();
    await expect(tzAfterReload).toContainText('America/Los_Angeles');
    await expect(tzAfterReload).toContainText('UTC-08:00');
    expect(await page.evaluate(() => localStorage.getItem('ao.tz'))).toBe('AUTO');
  });
});
