import { expect, test, type Page } from '@playwright/test';

/**
 * 首跑清单 E2E（小舍 P2）：Playwright `page.route` 在测试进程内 mock 后端（不进入产品代码）。
 * 覆盖：① 数据齐 → 4/5 已完成 + 第 5 步「稍后开放」+ 下一步按钮链接；② 接口 500 → 该步「暂时无法检查」+ 重试后恢复；
 * ③ MEMBER 只读（无写权限）：可见进度 3/5、无操作按钮、提示「由管理员完成」。
 */
const OWNER_PERMISSIONS = [
  'workspace:read',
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

function pageOf<T>(items: T[]) {
  return {
    content: items,
    page: 0,
    size: 100,
    totalElements: items.length,
    totalPages: 1,
  };
}

async function mockChecklist(
  page: Page,
  options: { failCampaignsAttempts?: number } = {},
): Promise<void> {
  let campaignsFailRemaining = options.failCampaignsAttempts ?? 0;
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname;
    const method = request.method();
    const json = (body: unknown, status = 200) =>
      route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    const problem = (status: number, code: string) =>
      json({ status, title: 'Error', code }, status);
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

    const meMatch = path.match(/^\/api\/v1\/workspaces\/(ws-[12])\/me$/);
    if (method === 'GET' && meMatch) {
      const ws = meMatch[1];
      if (!authed) return problem(401, 'UNAUTHENTICATED');
      return json({
        workspaceId: ws,
        membershipStatus: 'ACTIVE',
        roleCodes: ws === 'ws-1' ? ['OWNER'] : ['MEMBER'],
        permissions: ws === 'ws-1' ? OWNER_PERMISSIONS : MEMBER_PERMISSIONS,
      });
    }
    if (!authed) return problem(401, 'UNAUTHENTICATED');

    const wsMatch = path.match(/^\/api\/v1\/workspaces\/(ws-[12])\/(.+)$/);
    const sub = wsMatch?.[2] ?? '';
    if (method === 'GET' && sub === 'network-accounts') {
      return json(
        pageOf([
          {
            id: 'acc-1',
            networkId: 'net-1',
            networkCode: 'BONUSARRIVE',
            label: 'bonus-main',
            externalAccountId: '1234567890',
            status: 'ACTIVE',
            credentialStatus: 'CONFIGURED',
            syncStatus: 'OK',
            createdAt: '2026-12-30T08:00:00Z',
            updatedAt: '2026-12-30T08:00:00Z',
          },
        ]),
      );
    }
    if (method === 'GET' && sub === 'offers') {
      return json(pageOf([{ id: 'offer-1', name: 'US Cashback', status: 'ACTIVE' }]));
    }
    if (method === 'GET' && sub === 'campaigns') {
      if (campaignsFailRemaining > 0) {
        // 失败若干次（初始 + shouldRetryQuery 仅重试 1 次）：验证 500 降级 + 手动重试恢复
        campaignsFailRemaining -= 1;
        return problem(500, 'INTERNAL_SERVER_ERROR');
      }
      return json(
        pageOf([
          {
            id: 'camp-1',
            name: 'US Cashback DRAFT',
            status: 'DRAFT',
            offerId: 'offer-1',
            trafficSourceCode: 'GOOGLE_ADS',
            country: 'US',
            tags: [],
            adGroups: [],
          },
        ]),
      );
    }
    if (method === 'GET' && sub === 'traffic-source-accounts') {
      return json([
        {
          id: 'tsa-1',
          workspaceId: 'ws-1',
          trafficSource: 'GOOGLE_ADS',
          externalAccountId: '1234567890',
          name: 'Google Ads Main',
          currency: 'USD',
          timezone: 'America/New_York',
          status: 'ACTIVE',
          adsPushEnabled: true,
          tokenVersion: 1,
          lastPushAt: null,
          createdAt: '2026-12-30T08:00:00Z',
          updatedAt: '2026-12-30T08:00:00Z',
        },
      ]);
    }
    if (method === 'GET' && sub === 'campaigns/camp-1/launch-tasks') {
      return json([
        {
          id: 'lt-1',
          campaignId: 'camp-1',
          action: 'CREATE_CAMPAIGN',
          status: 'QUEUED',
          trafficSourceAccountId: 'tsa-1',
          createdAt: '2026-12-30T08:00:00Z',
          updatedAt: '2026-12-30T08:00:00Z',
        },
      ]);
    }
    return problem(404, 'NOT_FOUND');
  });
}

async function loginAndEnter(page: Page, workspaceName: RegExp, urlPattern: RegExp): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('邮箱').fill('owner@example.com');
  await page.getByLabel('密码').fill('Password123!');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page).toHaveURL(/\/choose-workspace$/);
  await page.getByRole('button', { name: workspaceName }).click();
  await expect(page).toHaveURL(urlPattern);
}

test.describe('Dashboard 首跑清单', () => {
  test('数据齐：4/5 已完成 + 第 5 步稍后开放 + 下一步按钮指向设计路由', async ({ page }) => {
    await mockChecklist(page);
    await loginAndEnter(page, /Acme/, /\/w\/ws-1$/);

    await expect(page.getByRole('heading', { name: '首跑清单' })).toBeVisible();
    await expect(page.getByText('4/5 已完成')).toBeVisible();
    await expect(page.getByRole('progressbar', { name: '首跑进度' })).toHaveAttribute(
      'aria-valuenow',
      '4',
    );
    await expect(page.getByText('稍后开放', { exact: true }).first()).toBeVisible();
    await expect(page.getByRole('link', { name: '配置流量源' })).toHaveAttribute(
      'href',
      '/w/ws-1/settings/integrations#traffic-source-accounts',
    );
    await expect(page.getByRole('link', { name: '创建 Launch Task' })).toHaveAttribute(
      'href',
      '/w/ws-1/campaigns/camp-1?tab=launch-tasks',
    );
    await expect(page.getByRole('link', { name: '去建 Campaign' })).toHaveAttribute(
      'href',
      '/w/ws-1/campaigns/new',
    );
  });

  test('接口 500：该步「暂时无法检查」+ 重试后恢复 4/5', async ({ page }) => {
    // 失败 2 次（初始 + shouldRetryQuery 仅重试 1 次）→ 页面进入降级态；点击重试按钮（第 3 次）恢复
    await mockChecklist(page, { failCampaignsAttempts: 2 });
    await loginAndEnter(page, /Acme/, /\/w\/ws-1$/);

    await expect(page.getByRole('heading', { name: '首跑清单' })).toBeVisible();
    await expect(page.getByText('2/5 已完成')).toBeVisible({ timeout: 15_000 });
    await expect(page.getByText('暂时无法检查').first()).toBeVisible();
    await expect(page.getByRole('button', { name: '重试未加载的步骤' })).toBeVisible();

    await page.getByRole('button', { name: '重试未加载的步骤' }).click();
    await expect(page.getByText('4/5 已完成')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('稍后开放', { exact: true }).first()).toBeVisible();
  });

  test('MEMBER 只读：可见进度 3/5，无操作按钮，提示「由管理员完成」', async ({ page }) => {
    await mockChecklist(page);
    await loginAndEnter(page, /Beta/, /\/w\/ws-2$/);

    await expect(page.getByRole('heading', { name: '首跑清单' })).toBeVisible();
    await expect(page.getByText('3/5 已完成')).toBeVisible();
    await expect(page.getByText('由管理员完成').first()).toBeVisible();
    await expect(page.getByText('稍后开放', { exact: true }).first()).toBeVisible();
    // 只读成员：按钮/链接不渲染
    await expect(page.getByRole('link', { name: '去配置' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: '去建 Offer' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: '去建 Campaign' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: '配置流量源' })).toHaveCount(0);
    await expect(page.getByRole('link', { name: '创建 Launch Task' })).toHaveCount(0);
  });
});
