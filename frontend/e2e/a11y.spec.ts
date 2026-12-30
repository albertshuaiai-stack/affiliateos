import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';

/**
 * 无障碍扫描（axe；lead 2026-12-31 批准 `@axe-core/playwright` 为 devDependency，仅测试用、不进 bundle）。
 * 覆盖 F1–F4 关键页：登录 / 选择工作区 / 首页首跑清单 / 平台账号 / Campaigns 列表 / Campaign 详情 /
 * 转化列表 / 我的资料 / 成员与角色 / 审计日志 / 集成与流量源。
 * 仅跑 WCAG 2.0/2.1 A + AA 规则（best-practice 规则不计入阻断）；page.route mock 仅测试进程内。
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
  'affiliate:credentials_manage',
  'campaigns:read',
  'campaigns:manage',
  'tracking:read',
  'tracking:manage',
];

const NOW = '2026-12-30T08:00:00Z';

const WORKSPACES = [
  { id: 'ws-1', name: 'Acme', slug: 'acme', status: 'ACTIVE' },
  { id: 'ws-2', name: 'Beta', slug: 'beta', status: 'ACTIVE' },
];

function pageOf<T>(items: T[], size = 20) {
  return {
    content: items,
    page: 0,
    size,
    totalElements: items.length,
    totalPages: 1,
  };
}

const ACCOUNT = {
  id: 'acc-1',
  networkId: 'net-1',
  networkCode: 'BONUSARRIVE',
  label: 'bonus-main',
  externalAccountId: '1234567890',
  status: 'ACTIVE',
  credentialStatus: 'CONFIGURED',
  syncStatus: 'OK',
  createdAt: NOW,
  updatedAt: NOW,
};

const OFFER = {
  id: 'offer-1',
  programId: 'prog-1',
  name: 'US Cashback',
  externalOfferId: 'OFF-1',
  status: 'ACTIVE',
  landingUrl: 'https://example.com/us',
  trackingUrl: 'https://example.com/track',
  countries: ['US', 'CA'],
  updatedAt: NOW,
};

const CAMPAIGN = {
  id: 'camp-1',
  workspaceId: 'ws-1',
  trafficSourceId: 'ts-1',
  trafficSourceCode: 'GOOGLE_ADS',
  offerId: 'offer-1',
  offerName: 'US Cashback',
  name: 'US Cashback DRAFT',
  code: 'us-cashback-draft',
  description: 'axe scan fixture',
  status: 'DRAFT',
  country: 'US',
  language: 'en',
  dailyBudget: '20.00',
  budgetCurrency: 'USD',
  targetType: 'NONE',
  targetValue: null,
  startDate: null,
  endDate: null,
  autoTagging: false,
  tags: ['q1'],
  adGroups: [
    {
      id: 'ag-1',
      campaignId: 'camp-1',
      name: 'Main',
      status: 'DRAFT',
      createdAt: NOW,
      updatedAt: NOW,
    },
  ],
  createdAt: NOW,
  updatedAt: NOW,
};

const TSA = {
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
  createdAt: NOW,
  updatedAt: NOW,
};

const CONVERSION = {
  id: 'cv-1',
  workspaceId: 'ws-1',
  networkAccountId: 'acc-1',
  externalConversionId: 'EXT-1001',
  externalOrderId: 'ORD-1001',
  status: 'PENDING',
  matchStatus: 'MATCHED',
  attributionLevel: 'CLICK',
  trafficSource: 'BONUSARRIVE',
  externalAccountId: '1234567890',
  externalCampaignId: 'GA-CAMP-1',
  externalAdgroupId: 'GA-AG-1',
  externalAdId: 'GA-AD-1',
  externalClickId: 'gclid-abc',
  campaignId: 'camp-1',
  adgroupId: 'ag-1',
  offerId: 'offer-1',
  campaignLocalDate: '2026-12-30',
  amount: '59.99',
  amountCurrency: 'USD',
  commissionAmount: '6.00',
  commissionCurrency: 'USD',
  conversionTime: '2026-12-30T15:01:00Z',
  receivedAt: '2026-12-30T15:02:00Z',
  lastEventAt: '2026-12-30T15:02:00Z',
  isTest: false,
  attributionVersion: 1,
  attributionModelVersion: 'v2',
  attributionMethod: 'PLATFORM_LAST_CLICK_SUBID',
  attributionWindow: '30d',
  firstWebhookEventId: 'evt-1',
  lastWebhookEventId: 'evt-2',
  createdAt: NOW,
  updatedAt: NOW,
};

const MEMBER = {
  membershipId: 'm-1',
  userId: 'user-1',
  email: 'owner@example.com',
  displayName: 'Owner One',
  status: 'ACTIVE',
  joinedAt: NOW,
  createdAt: NOW,
  roles: [{ code: 'OWNER', name: '所有者' }],
};

const AUDIT = {
  id: 'al-1',
  workspaceId: 'ws-1',
  actorUserId: 'user-1',
  actorType: 'USER',
  agentRunId: null,
  correlationId: 'corr-1',
  action: 'workspace.member.roles_updated',
  resourceType: 'membership',
  resourceId: 'm-1',
  outcome: 'SUCCESS',
  ipAddress: '203.0.113.10',
  userAgent: 'axe-scanner',
  metadata: { from: 'MEMBER', to: 'ADMIN' },
  createdAt: NOW,
};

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

    if (method === 'GET' && path === '/api/v1/workspaces/ws-1/affiliate-networks') {
      return json([
        {
          id: 'net-1',
          code: 'BONUSARRIVE',
          name: 'BonusArrive',
          websiteUrl: 'https://bonusarrive.com',
          defaultCurrency: 'USD',
          status: 'ACTIVE',
        },
      ]);
    }
    const sub = path.replace(/^\/api\/v1\/workspaces\/ws-1\//, '');
    if (method === 'GET' && sub === 'network-accounts') return json(pageOf([ACCOUNT]));
    if (method === 'GET' && sub === 'offers') return json(pageOf([OFFER]));
    if (method === 'GET' && sub === 'campaigns') return json(pageOf([CAMPAIGN]));
    if (method === 'GET' && sub === 'campaigns/camp-1') {
      return json({
        campaign: CAMPAIGN,
        offer: {
          offerId: 'offer-1',
          name: 'US Cashback',
          externalOfferId: 'OFF-1',
          landingUrl: 'https://example.com/us',
          trackingUrl: 'https://example.com/track',
          countries: ['US', 'CA'],
          status: 'ACTIVE',
          networkAccountId: 'acc-1',
          networkCode: 'BONUSARRIVE',
          accountExternalAccountId: '1234567890',
        },
        mappings: [],
      });
    }
    if (method === 'GET' && sub === 'campaigns/camp-1/launch-tasks') return json([]);
    if (method === 'GET' && sub === 'traffic-source-accounts') return json([TSA]);
    if (method === 'GET' && sub === 'traffic-sources') {
      return json([
        { id: 'ts-1', code: 'GOOGLE_ADS', name: 'Google Ads', type: 'SEARCH', status: 'ACTIVE' },
        { id: 'ts-2', code: 'BING_ADS', name: 'Bing Ads', type: 'SEARCH', status: 'ACTIVE' },
      ]);
    }
    if (method === 'GET' && sub === 'conversions') {
      return json(pageOf([CONVERSION], 20));
    }
    if (method === 'GET' && sub === 'members') return json(pageOf([MEMBER]));
    if (method === 'GET' && sub === 'audit-logs') return json(pageOf([AUDIT]));
    return problem(404, 'NOT_FOUND');
  });
}

async function expectNoViolations(page: Page, label: string): Promise<void> {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze();
  const summary = results.violations.map((violation) => ({
    id: violation.id,
    impact: violation.impact,
    nodes: violation.nodes.length,
    targets: violation.nodes.slice(0, 3).map((node) => node.target.join(' ')),
  }));
  expect(summary, `${label} 存在无障碍违规：${JSON.stringify(summary, null, 2)}`).toEqual([]);
}

test.describe('无障碍扫描（axe，WCAG A/AA）', () => {
  test('F1–F4 关键页无 WCAG A/AA 违规', async ({ page }) => {
    await mockApi(page);

    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1, name: '登录' })).toBeVisible();
    await expectNoViolations(page, '/login');

    await page.getByLabel('邮箱').fill('owner@example.com');
    await page.getByLabel('密码').fill('Password123!');
    await page.getByRole('button', { name: '登录' }).click();
    await expect(page).toHaveURL(/\/choose-workspace$/);
    await expect(page.getByRole('heading', { name: '选择工作区' })).toBeVisible();
    await expectNoViolations(page, '/choose-workspace');

    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);
    await expect(page.getByRole('heading', { name: '首跑清单' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1（首页/首跑清单）');

    await page.goto('/w/ws-1/affiliate/accounts');
    await expect(page.getByRole('heading', { name: '平台账号' })).toBeVisible();
    await expect(page.getByText('bonus-main')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/affiliate/accounts');

    await page.goto('/w/ws-1/campaigns');
    await expect(page.getByRole('heading', { name: 'Campaigns', level: 1 })).toBeVisible();
    await expect(page.getByText('US Cashback DRAFT')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/campaigns');

    await page.goto('/w/ws-1/campaigns/camp-1');
    await expect(page.getByRole('heading', { name: 'US Cashback DRAFT' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/campaigns/camp-1（概览）');

    await page.goto('/w/ws-1/tracking/conversions');
    await expect(page.getByText('EXT-1001')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/tracking/conversions');

    await page.goto('/w/ws-1/settings/profile');
    await expect(page.getByRole('heading', { name: '我的资料' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/settings/profile');

    await page.goto('/w/ws-1/settings/members');
    await expect(page.getByText('Owner One')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/settings/members');

    await page.goto('/w/ws-1/settings/audit');
    await expect(page.getByText('workspace.member.roles_updated')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/settings/audit');

    await page.goto('/w/ws-1/settings/integrations');
    await expect(page.getByRole('heading', { name: '集成与流量源' })).toBeVisible();
    await expect(page.getByText('Google Ads Main')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/settings/integrations');
  });
});
