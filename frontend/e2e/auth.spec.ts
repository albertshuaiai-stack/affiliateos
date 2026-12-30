import { expect, test, type Page } from '@playwright/test';

/**
 * F1 认证与外框 E2E：用 Playwright 的 page.route 在**测试进程内**模拟后端（不修改产品代码、不引入生产 mock/后门；
 * P1-5）。fixture 形状对齐 4.1 auth / GET workspaces / G1 workspaces/{ws}/me。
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
  'campaigns:read',
  'campaigns:manage',
  'tracking:read',
  'tracking:manage',
];
const MEMBER_PERMISSIONS = ['workspace:read', 'affiliate:read', 'campaigns:read'];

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
    const problem = (status: number, code: string) =>
      json({ status, title: 'Error', code }, status);
    const header = request.headers()['authorization'] ?? '';
    const authed = header === 'Bearer access-1' || header === 'Bearer access-2';
    const postBody = (): Record<string, unknown> => {
      try {
        return JSON.parse(request.postData() ?? '{}') as Record<string, unknown>;
      } catch {
        return {};
      }
    };

    if (method === 'POST' && path === '/api/v1/auth/login') {
      const body = postBody();
      if (body.email === 'owner@example.com' && body.password === 'Password123!') {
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
      return problem(401, 'INVALID_CREDENTIALS');
    }
    if (method === 'POST' && path === '/api/v1/auth/logout') {
      return route.fulfill({ status: 204 });
    }
    if (method === 'POST' && path === '/api/v1/auth/register') {
      return json({ message: 'generic' }, 202);
    }
    if (method === 'POST' && path === '/api/v1/auth/verify-email') {
      return route.fulfill({ status: 204 });
    }
    if (method === 'POST' && path === '/api/v1/auth/resend-verification') {
      return json({ message: 'generic' }, 202);
    }
    if (method === 'GET' && path === '/api/v1/auth/me') {
      return authed
        ? json({
            userId: 'user-1',
            email: 'owner@example.com',
            tokenType: 'Bearer',
            authenticated: true,
          })
        : problem(401, 'UNAUTHENTICATED');
    }
    if (method === 'GET' && path === '/api/v1/workspaces') {
      return authed ? json(WORKSPACES) : problem(401, 'UNAUTHENTICATED');
    }
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/me') {
      return authed
        ? json({
            workspaceId: 'ws-1',
            membershipStatus: 'ACTIVE',
            roleCodes: ['OWNER'],
            permissions: OWNER_PERMISSIONS,
          })
        : problem(401, 'UNAUTHENTICATED');
    }
    if (method === 'GET' && path === '/api/v1/workspaces/ws-2/me') {
      return authed
        ? json({
            workspaceId: 'ws-2',
            membershipStatus: 'ACTIVE',
            roleCodes: ['MEMBER'],
            permissions: MEMBER_PERMISSIONS,
          })
        : problem(401, 'UNAUTHENTICATED');
    }
    return problem(404, 'NOT_FOUND');
  });
}

test.describe('F1 认证与外壳', () => {
  test('登录 → 选择工作区 → 进入工作区外壳 → 退出登录', async ({ page }) => {
    await mockApi(page);
    await page.goto('/login');
    await page.getByLabel('邮箱').fill('owner@example.com');
    await page.getByLabel('密码').fill('Password123!');
    await page.getByRole('button', { name: '登录' }).click();

    await expect(page).toHaveURL(/\/choose-workspace$/);
    await expect(page.getByRole('heading', { name: '选择工作区' })).toBeVisible();

    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Acme' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Campaigns' })).toBeVisible();
    await expect(page.getByRole('heading', { name: /欢迎回来/ })).toBeVisible();

    await page.getByRole('button', { name: '退出登录' }).click();
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { level: 1, name: '登录' })).toBeVisible();
  });

  test('邮箱验证链接：自动验证成功并清掉 URL 上的 token', async ({ page }) => {
    await mockApi(page);
    await page.goto('/verify-email?token=good-token');
    await expect(page.getByRole('heading', { level: 1, name: '邮箱已验证' })).toBeVisible();
    await expect(page).toHaveURL(/\/verify-email$/);
    await expect(page.getByRole('link', { name: '去登录' })).toBeVisible();
  });

  test('注册成功（202）→ 提示查收验证邮件', async ({ page }) => {
    await mockApi(page);
    await page.goto('/register');
    await page.getByLabel('邮箱').fill('owner@example.com');
    await page.getByLabel('显示名称').fill('Owner');
    await page.getByLabel('密码').fill('Password123!');
    await page.getByRole('button', { name: '注册' }).click();
    await expect(page.getByRole('heading', { level: 1, name: '查收验证邮件' })).toBeVisible();
    await expect(page.getByText(/验证邮件已发送到 owner@example.com/)).toBeVisible();
  });
});
