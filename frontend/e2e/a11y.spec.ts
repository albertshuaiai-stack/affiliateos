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
  'commission:read',
  'analytics:read',
  'analytics:export',
  'analytics:manage',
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
    if (method === 'GET' && path === '/api/v1/workspaces/ws-2/me') {
      return authed
        ? json({
            workspaceId: 'ws-2',
            membershipStatus: 'ACTIVE',
            roleCodes: ['MEMBER'],
            permissions: ['workspace:read', 'affiliate:read', 'campaigns:read'],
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

    // ===== F5（4.10.4 / 4.10.6）扫描用夹具 =====
    const REPORT_META = {
      dateFrom: '2026-12-01',
      dateTo: '2026-12-30',
      currency: 'USD',
      generatedAt: NOW,
      freshness: { lastRefreshRunId: 'run-2', lastSuccessAt: NOW, maxMetricDate: '2026-12-29' },
      formulaVersion: 'v2',
      timezoneNote: '指标日按账户时区；数据状态按 UTC 与最近 92 天判定',
      dataState: 'PROVISIONAL',
      flags: ['FX_MISSING'],
      disclosure:
        '本报表为可归因贡献毛利（估算）/贡献利润，不是净利润；未含其他成本（内容、工具/软件、人工、退款/税、其他渠道投放等）。',
    };
    const TOTALS = {
      impressions: 120000,
      clicks: 2400,
      cost: '160.000000',
      conversions: { approved: 9, pending: 2, rejected: 1, reversed: 0 },
      commission: {
        approved: '335.840000',
        pending: '19.200000',
        rejected: '4.800000',
        reversed: '0.000000',
      },
      unmatched: { conversions: 2, commission: '6.000000' },
    };
    const KPIS = {
      ctr: '0.020000',
      cvr: '0.003750',
      cpa: '17.777778',
      epc: null,
      roas: null,
      roi: null,
      contributionMargin: null,
    };
    if (method === 'GET' && sub === 'analytics/data-freshness') {
      const fresh = {
        lastSuccessAt: NOW,
        maxMetricDate: '2026-12-29',
        lagSeconds: 1800,
        stale: false,
      };
      const stale = {
        lastSuccessAt: NOW,
        maxMetricDate: '2026-12-29',
        lagSeconds: 900,
        stale: true,
      };
      return json({
        cost: fresh,
        conversion: stale,
        revenue: stale,
        lastRefreshRunId: 'run-2',
        overallStale: true,
      });
    }
    if (method === 'GET' && sub === 'analytics/refresh-runs') {
      return json(
        pageOf([
          {
            refreshRunId: 'run-2',
            workspaceId: 'ws-1',
            triggerType: 'MANUAL',
            sourceScope: 'ALL',
            windowFrom: '2026-12-20',
            windowTo: '2026-12-29',
            status: 'PARTIAL',
            formulaVersion: 'v2',
            daysTotal: 10,
            daysSucceeded: 9,
            daysFailed: 1,
            rowsWritten: 1234,
            errorSummary: '1 day failed: 2026-12-24',
            startedAt: NOW,
            finishedAt: NOW,
            createdAt: NOW,
          },
        ]),
      );
    }
    if (method === 'GET' && sub === 'analytics/settings') {
      return json({
        workspaceId: 'ws-1',
        displayTimezone: 'Asia/Shanghai',
        weekStart: 1,
        updatedBy: 'user-1',
        updatedAt: NOW,
      });
    }
    if (method === 'GET' && sub === 'analytics/overview') {
      if (url.searchParams.get('dateFrom') === '1999-01-01') {
        return problem(500, 'INTERNAL_SERVER_ERROR');
      }
      return json({
        meta: REPORT_META,
        totals: TOTALS,
        kpis: KPIS,
        byCurrency: [{ currency: 'USD', totals: TOTALS, kpis: KPIS }],
      });
    }
    if (method === 'GET' && sub === 'analytics/performance') {
      return json({
        meta: REPORT_META,
        rows: [
          {
            key: { id: 'camp-1', label: 'US Cashback DRAFT', type: 'campaign' },
            currency: 'USD',
            measures: TOTALS,
            kpis: KPIS,
          },
        ],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
      });
    }
    if (method === 'GET' && sub === 'analytics/exports') {
      const status = url.searchParams.get('status') ?? '';
      if (status === 'FAILED') {
        return json({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      }
      return json(
        pageOf([
          {
            exportId: 'exp-1',
            reportType: 'OVERVIEW_TREND',
            params: { dateFrom: '2026-12-01', dateTo: '2026-12-30' },
            status: 'SUCCEEDED',
            rowCount: 120,
            fileSizeBytes: 20480,
            errorCode: null,
            errorMessage: null,
            createdAt: NOW,
            startedAt: NOW,
            finishedAt: NOW,
            expiresAt: '2027-01-06T10:00:05Z',
            downloadedCount: 0,
            requestedBy: 'user-1',
          },
        ]),
      );
    }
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
    test.setTimeout(120_000);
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

    // ===== F5（4.10.4/4.10.6）页面 + 门禁/占位/403/404/空态/错误态（小稽 P2） =====
    await page.goto('/w/ws-1/analytics/overview');
    await expect(page.getByRole('heading', { name: '核心指标' })).toBeVisible();
    await expect(page.getByText('数据状态').first()).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/overview');

    await page.goto('/w/ws-1/analytics/performance');
    await expect(page.getByText('US Cashback DRAFT')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/performance');

    await page.goto('/w/ws-1/analytics/exports');
    await expect(page.getByRole('heading', { name: '创建导出' })).toBeVisible();
    await expect(page.getByRole('heading', { name: '导出任务' })).toBeVisible();
    await expect(page.getByRole('table').getByText('已完成')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/exports（列表）');

    await page.goto('/w/ws-1/analytics/exports?status=FAILED');
    await expect(page.getByText('暂无导出任务')).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/exports?status=FAILED（空态）');

    await page.goto('/w/ws-1/analytics/overview?dateFrom=1999-01-01');
    await expect(page.getByRole('alert').first()).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/overview?dateFrom=1999-01-01（错误态）');

    await page.goto('/w/ws-1/analytics/revenue');
    await expect(page.getByText('收入报表暂未开放', { exact: true })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/revenue（门禁）');

    await page.goto('/w/ws-1/analytics/anomalies');
    await expect(page.getByRole('heading', { name: '异常' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/analytics/anomalies（占位）');

    await page.goto('/w/ws-1/commission/as-of');
    await expect(page.getByText('截至报表（as-of）暂未开放', { exact: true })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/commission/as-of（门禁）');

    await page.goto('/w/ws-1/commission/transactions');
    await expect(page.getByRole('heading', { name: '佣金分录' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/commission/transactions（占位）');

    await page.goto('/w/ws-2/analytics/overview');
    await expect(page.getByRole('heading', { name: '无权限访问' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-2/analytics/overview（403）');

    await page.goto('/w/ws-1/no-such-page');
    await expect(page.getByRole('heading', { name: '页面不存在' })).toBeVisible();
    await expectNoViolations(page, '/w/ws-1/no-such-page（404）');
  });
});

// i18n v1.4：英文界面关键页同样跑 axe（0 violations 不放松）
test.describe('无障碍扫描（英文界面 · B1 范围）', () => {
  test.use({ locale: 'en-US' });

  test('EN：登录 / 选择工作区 / 我的资料（含语言与时区控件）无 WCAG A/AA 违规', async ({
    page,
  }) => {
    await mockApi(page);

    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await expectNoViolations(page, 'EN /login');

    await page.getByLabel('Email').fill('owner@example.com');
    await page.getByLabel('Password').fill('Password123!');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/choose-workspace$/);
    await expect(page.getByRole('heading', { name: 'Choose a workspace' })).toBeVisible();
    await expectNoViolations(page, 'EN /choose-workspace');

    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);
    await page.goto('/w/ws-1/settings/profile');
    await expect(page.getByRole('heading', { name: 'Profile' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Preferences' })).toBeVisible();
    await expectNoViolations(page, 'EN /w/ws-1/settings/profile');
  });
});

// 中文残留扫描（EN 界面）：白名单仅「中文」语言切换按钮；任何其它 CJK 残留即失败。
async function expectNoChineseResidual(page: Page, label: string): Promise<void> {
  const text = await page.locator('body').innerText();
  const cleaned = text.split('中文').join('');
  const found = cleaned.match(/[\u4e00-\u9fff]+/g) ?? [];
  expect(found, `${label} 中文残留：${found.slice(0, 12).join(' | ')}`).toEqual([]);
}

test.describe('英文界面全站（axe + 无中文残留；i18n 门禁）', () => {
  test.use({ locale: 'en-US' });

  test('EN：登录 → 工作区/设置/各业务模块/F5 全站关键页：0 WCAG A/AA 违规 + 无中文残留', async ({
    page,
  }) => {
    // 全站顺序扫描（~21 页 axe + 中文残留）+ 慢机余量：默认 30s 会超时（小测 01-02 复跑 30.1s 超时）
    test.setTimeout(120_000);
    await mockApi(page);
    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await expectNoViolations(page, 'EN /login');
    await expectNoChineseResidual(page, 'EN /login');
    await page.getByLabel('Email').fill('owner@example.com');
    await page.getByLabel('Password').fill('Password123!');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/choose-workspace$/);
    await expect(page.getByRole('heading', { name: 'Choose a workspace' })).toBeVisible();
    await expectNoViolations(page, 'EN /choose-workspace');
    await expectNoChineseResidual(page, 'EN /choose-workspace');
    await page.getByRole('button', { name: /Acme/ }).click();
    await expect(page).toHaveURL(/\/w\/ws-1$/);

    const scan = async (path: string, readyText: string, label: string): Promise<void> => {
      await page.goto(path);
      await expect(page.getByText(readyText).first()).toBeVisible({ timeout: 10_000 });
      await expectNoViolations(page, `EN ${label}`);
      await expectNoChineseResidual(page, `EN ${label}`);
    };

    await scan('/w/ws-1', 'Welcome back', '/w/ws-1（首页）');
    await scan('/w/ws-1/affiliate/networks', 'Networks', '/affiliate/networks');
    await scan('/w/ws-1/affiliate/accounts', 'bonus-main', '/affiliate/accounts');
    await scan('/w/ws-1/campaigns', 'US Cashback DRAFT', '/campaigns');
    await scan('/w/ws-1/campaigns/camp-1', 'US Cashback DRAFT', '/campaigns/camp-1');
    await scan('/w/ws-1/tracking/conversions', 'EXT-1001', '/tracking/conversions');
    await scan('/w/ws-1/settings/profile', 'Preferences', '/settings/profile');
    await scan('/w/ws-1/settings/members', 'Owner One', '/settings/members');
    await scan('/w/ws-1/settings/invitations', 'Create invitation', '/settings/invitations');
    await scan('/w/ws-1/settings/workspace', 'Workspace details', '/settings/workspace');
    await scan('/w/ws-1/settings/audit', 'workspace.member.roles_updated', '/settings/audit');
    await scan('/w/ws-1/settings/integrations', 'Google Ads Main', '/settings/integrations');
    await scan('/w/ws-1/analytics/overview', 'Key metrics', '/analytics/overview');
    await scan('/w/ws-1/analytics/performance', 'US Cashback DRAFT', '/analytics/performance');
    await scan('/w/ws-1/analytics/exports', 'Export jobs', '/analytics/exports（列表）');
    await scan(
      '/w/ws-1/analytics/exports?status=FAILED',
      'No export jobs yet',
      '/analytics/exports（空态）',
    );
    await scan(
      '/w/ws-1/analytics/overview?dateFrom=1999-01-01',
      'Retry',
      '/analytics/overview（错误态）',
    );
    await scan(
      '/w/ws-1/analytics/revenue',
      'Revenue report is not available yet',
      '/analytics/revenue（门禁）',
    );
    await scan('/w/ws-1/analytics/anomalies', 'Anomalies', '/analytics/anomalies（占位）');
    await scan(
      '/w/ws-1/commission/as-of',
      'As-of report is not available yet',
      '/commission/as-of（门禁）',
    );
    await scan(
      '/w/ws-1/commission/transactions',
      'Commission entries',
      '/commission/transactions（占位）',
    );

    await page.goto('/w/ws-2/analytics/overview');
    await expect(page.getByRole('heading').first()).toBeVisible();
    await expectNoViolations(page, 'EN /w/ws-2/analytics/overview（403）');
    await expectNoChineseResidual(page, 'EN /w/ws-2/analytics/overview（403）');
    await page.goto('/w/ws-1/no-such-page');
    await expect(page.getByRole('heading').first()).toBeVisible();
    await expectNoViolations(page, 'EN /w/ws-1/no-such-page（404）');
    await expectNoChineseResidual(page, 'EN /w/ws-1/no-such-page（404）');
  });
});
