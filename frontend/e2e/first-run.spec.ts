import { expect, test, type Page } from '@playwright/test';

/**
 * 首跑清单 E2E（小舍 P2）：Playwright `page.route` 在测试进程内 mock 后端（不进入产品代码）。
 * 覆盖：① 数据齐 → 4/5 已完成 + 第 5 步「稍后开放」+ 下一步按钮链接；② 接口 500 → 该步「暂时无法检查」+ 重试后恢复。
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
    if (!authed) return problem(401, 'UNAUTHENTICATED');

    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/network-accounts') {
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
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/offers') {
      return json(pageOf([{ id: 'offer-1', name: 'US Cashback', status: 'ACTIVE' }]));
    }
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/campaigns') {
      if (campaignsFailRemaining > 0) {
        // 失败若干次（覆盖 TanStack Query 默认重试 3 次 → 初始 + 3 重试 = 4 次）：用于验证 500 降级 + 手动重试恢复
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
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/traffic-source-accounts') {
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
    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/campaigns/camp-1/launch-tasks') {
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

async function loginAndEnterWorkspace(page: Page): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('邮箱').fill('owner@example.com');
  await page.getByLabel('密码').fill('Password123!');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page).toHaveURL(/\/choose-workspace$/);
  await page.getByRole('button', { name: /Acme/ }).click();
  await expect(page).toHaveURL(/\/w\/ws-1$/);
}

test.describe('Dashboard 首跑清单', () => {
  test('数据齐：4/5 已完成 + 第 5 步稍后开放 + 下一步按钮指向设计路由', async ({ page }) => {
    await mockChecklist(page);
    await loginAndEnterWorkspace(page);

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
    await loginAndEnterWorkspace(page);

    await expect(page.getByRole('heading', { name: '首跑清单' })).toBeVisible();
    await expect(page.getByText('2/5 已完成')).toBeVisible({ timeout: 15_000 });
    await expect(page.getByText('暂时无法检查').first()).toBeVisible();
    await expect(page.getByRole('button', { name: '重试未加载的步骤' })).toBeVisible();

    await page.getByRole('button', { name: '重试未加载的步骤' }).click();
    await expect(page.getByText('4/5 已完成')).toBeVisible({ timeout: 10_000 });
    await expect(page.getByText('稍后开放', { exact: true }).first()).toBeVisible();
  });
});
