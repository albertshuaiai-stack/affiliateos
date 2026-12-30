import { expect, test, type Page } from '@playwright/test';

/**
 * F2 Affiliate（4.3）流程 E2E（P2-1）：登录 → 进入工作区 → Affiliate 平台目录 → 平台账号创建 →
 * 详情页写入凭证（OWNER 写-only：保存后输入清空、不回显 secret、显示已配置）→ 刷新后仍为已配置 →
 * 删除凭证（确认对话框）→ 未配置。
 *
 * 后端用 Playwright `page.route` 在**测试进程内**模拟（与 auth.spec 同做法；不改产品代码、无生产 mock/后门；
 * 设计 P1-5）。fixture 形状对齐 4.1/4.2/G1 与 4.3 as-built DTO。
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
];

const WORKSPACES = [
  { id: 'ws-1', name: 'Acme', slug: 'acme', status: 'ACTIVE' },
  { id: 'ws-2', name: 'Beta', slug: 'beta', status: 'ACTIVE' },
];

const NETWORKS = [
  {
    id: 'net-1',
    code: 'BONUSARRIVE',
    name: 'BonusArrive',
    websiteUrl: 'https://bonusarrive.com',
    defaultCurrency: 'USD',
    status: 'ACTIVE',
  },
];

interface AccountRow {
  id: string;
  networkId: string;
  networkCode: string;
  label: string;
  externalAccountId: string | null;
  status: string;
  credentialStatus: string;
  syncStatus: string;
  createdAt: string;
  updatedAt: string;
}

async function mockAffiliateApi(page: Page): Promise<void> {
  const accounts: AccountRow[] = [];
  const credentials = new Map<string, { credentialVersion: number; updatedAt: string }>();
  let seq = 1;
  const base = { createdAt: '2026-12-30T08:00:00Z', updatedAt: '2026-12-30T08:00:00Z' };

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const method = request.method();
    const path = new URL(request.url()).pathname;
    const json = (body: unknown, status = 200) =>
      route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    const problem = (status: number, code: string) =>
      json({ status, title: 'Error', code }, status);
    const header = request.headers()['authorization'] ?? '';
    const authed = header === 'Bearer access-1';
    const body = (): Record<string, unknown> => {
      try {
        return JSON.parse(request.postData() ?? '{}') as Record<string, unknown>;
      } catch {
        return {};
      }
    };
    const withCredential = (account: AccountRow) => ({
      ...account,
      credentialStatus: credentials.has(account.id) ? 'CONFIGURED' : 'NOT_CONFIGURED',
    });

    if (method === 'POST' && path === '/api/v1/auth/login') {
      const payload = body();
      if (payload.email === 'owner@example.com' && payload.password === 'Password123!') {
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
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/affiliate-networks') {
      return authed ? json(NETWORKS) : problem(401, 'UNAUTHENTICATED');
    }
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/network-accounts') {
      return authed
        ? json({
            content: accounts.map(withCredential),
            page: 0,
            size: 20,
            totalElements: accounts.length,
            totalPages: accounts.length > 0 ? 1 : 0,
          })
        : problem(401, 'UNAUTHENTICATED');
    }
    if (method === 'POST' && path === '/api/v1/workspaces/ws-1/network-accounts') {
      const payload = body();
      const created: AccountRow = {
        id: `acc-${++seq}`,
        networkId: String(payload.networkId ?? ''),
        networkCode: 'BONUSARRIVE',
        label: String(payload.label ?? ''),
        externalAccountId: payload.externalAccountId ? String(payload.externalAccountId) : null,
        status: 'ACTIVE',
        credentialStatus: 'NOT_CONFIGURED',
        syncStatus: 'NEVER_SYNCED',
        ...base,
      };
      accounts.push(created);
      return json(withCredential(created), 201);
    }
    const credentialMatch = path.match(
      /^\/api\/v1\/workspaces\/ws-1\/network-accounts\/([^/]+)\/credentials$/,
    );
    if (credentialMatch) {
      const account = accounts.find((item) => item.id === credentialMatch[1]);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      if (method === 'PUT') {
        const previous = credentials.get(account.id);
        const next = {
          credentialVersion: previous ? previous.credentialVersion + 1 : 1,
          updatedAt: '2026-12-30T09:00:00Z',
        };
        credentials.set(account.id, next);
        return json({
          credentialStatus: 'CONFIGURED',
          credentialVersion: next.credentialVersion,
          updatedAt: next.updatedAt,
        });
      }
      if (method === 'DELETE') {
        credentials.delete(account.id);
        return route.fulfill({ status: 204 });
      }
    }
    const accountMatch = path.match(/^\/api\/v1\/workspaces\/ws-1\/network-accounts\/([^/]+)$/);
    if (accountMatch) {
      const account = accounts.find((item) => item.id === accountMatch[1]);
      if (!account) return problem(404, 'NETWORK_ACCOUNT_NOT_FOUND');
      if (method === 'GET') return json(withCredential(account));
      if (method === 'PUT') {
        const payload = body();
        if (typeof payload.label === 'string') account.label = payload.label;
        if (typeof payload.externalAccountId === 'string') {
          account.externalAccountId = payload.externalAccountId || null;
        }
        if (typeof payload.status === 'string') account.status = payload.status;
        return json(withCredential(account));
      }
    }
    return problem(404, 'NOT_FOUND');
  });
}

test.describe('F2 Affiliate 4.3 流程', () => {
  test('登录 → 平台账号创建 → 凭证写-only（不回显；刷新后仍已配置）→ 删除凭证', async ({
    page,
  }) => {
    await mockAffiliateApi(page);
    const secret = 'e2e-super-secret-123';

    await page.goto('/login');
    await page.getByLabel('邮箱').fill('owner@example.com');
    await page.getByLabel('密码').fill('Password123!');
    await page.getByRole('button', { name: '登录' }).click();
    await expect(page).toHaveURL(/\/choose-workspace$/);
    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);
    // 首页（= Dashboard）显示首跑清单（无数据时 0/5；未接的模块不影响）
    await expect(page.getByRole('heading', { name: '首跑清单' })).toBeVisible();
    await expect(page.getByText('0/5 已完成')).toBeVisible();

    // 主导航 → Affiliate → 默认平台目录
    await page.getByRole('link', { name: 'Affiliate' }).click();
    await expect(page).toHaveURL(/\/w\/ws-1\/affiliate\/networks$/);
    await expect(page.getByRole('heading', { name: '平台目录' })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'BONUSARRIVE', exact: true })).toBeVisible();

    // 平台账号 → 新建账号
    await page.getByRole('link', { name: '平台账号' }).click();
    await expect(page.getByRole('heading', { name: '平台账号' })).toBeVisible();
    await page.getByRole('button', { name: '新建账号' }).first().click();
    await expect(
      page.getByLabel('平台', { exact: true }).locator('option', { hasText: 'BonusArrive' }),
    ).toHaveCount(1);
    await page.getByLabel('平台', { exact: true }).selectOption('net-1');
    await page.getByLabel('账号名称').fill('e2e-account');
    await page.getByLabel('外部账号 ID（可选）').fill('999888');
    await page.getByRole('button', { name: '创建账号' }).click();
    const row = page.getByRole('row', { name: /e2e-account/ });
    await expect(row).toBeVisible();
    await expect(row.getByText('未配置')).toBeVisible();

    // 详情 → 凭证（写-only）
    await row.getByRole('link', { name: '查看详情' }).click();
    await expect(page.getByRole('heading', { name: 'e2e-account' })).toBeVisible();
    await expect(page.getByRole('heading', { name: '凭证（仅所有者可见/可写）' })).toBeVisible();
    await page.getByLabel('凭证字段名 1').fill('apiKey');
    await page.getByLabel('凭证值 1').fill(secret);
    await page.getByRole('button', { name: '保存凭证' }).click();
    await expect(page.getByText(/凭证已保存（版本 v1/)).toBeVisible();
    await expect(page.getByLabel('凭证值 1')).toHaveValue('');
    await expect(page.getByLabel('凭证字段名 1')).toHaveValue('');
    await expect(page.locator('body')).not.toContainText(secret);
    await expect(page.getByText('已配置').first()).toBeVisible();

    // 刷新：会话恢复（refresh）→ 真实重取 G1/账号 → 仍为已配置，且不回显 secret
    await page.reload();
    await expect(page.getByRole('heading', { name: 'e2e-account' })).toBeVisible();
    await expect(page.getByRole('heading', { name: '凭证（仅所有者可见/可写）' })).toBeVisible();
    await expect(page.getByText('已配置').first()).toBeVisible();
    await expect(page.locator('body')).not.toContainText(secret);

    // 删除凭证（确认对话框）
    await page.getByRole('button', { name: '删除凭证' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByText('删除凭证？')).toBeVisible();
    // 高影响确认：先勾选「我已了解后果」，确认按钮才可用
    await dialog.getByRole('checkbox', { name: '我已了解后果' }).check();
    await dialog.getByRole('button', { name: '删除凭证' }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText('未配置').first()).toBeVisible();
    await expect(page.getByRole('button', { name: '删除凭证' })).toHaveCount(0);
  });
});
