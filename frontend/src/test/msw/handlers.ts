import { http, HttpResponse } from 'msw';
import { affiliateHandlers } from './affiliate-handlers';
import { analyticsHandlers } from './analytics-handlers';
import { API_BASE } from './base';
import { campaignHandlers } from './campaign-handlers';
import { trackingHandlers } from './tracking-handlers';
import { settingsHandlers } from './settings-handlers';

/** 契约测试 fixtures：按后端实际 DTO 形状构造（4.1 auth / workspaces / G1 workspaces/{ws}/me / 4.3 affiliate）。 */
export { API_BASE } from './base';

export const ACCESS_TOKEN = 'access-1';
export const REFRESH_TOKEN = 'refresh-1';
export const ROTATED_ACCESS_TOKEN = 'access-2';
export const ROTATED_REFRESH_TOKEN = 'refresh-2';
export const USER = { userId: 'user-1', email: 'owner@example.com' };
export const PASSWORD = 'Password123!';
export const WORKSPACE_ID = 'ws-1';
export const MEMBER_WORKSPACE_ID = 'ws-2';

export const WORKSPACES = [
  { id: 'ws-1', name: 'Acme', slug: 'acme', status: 'ACTIVE' },
  { id: 'ws-2', name: 'Beta', slug: 'beta', status: 'ACTIVE' },
];

/** G1 permissions（fixture：按后端种子权限码构造；不是前端角色→权限映射） */
export const OWNER_PERMISSIONS = [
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

export const MEMBER_PERMISSIONS = ['workspace:read', 'affiliate:read', 'campaigns:read'];

function isAuthed(request: Request): boolean {
  const header = request.headers.get('authorization');
  return header === `Bearer ${ACCESS_TOKEN}` || header === `Bearer ${ROTATED_ACCESS_TOKEN}`;
}

function problem(status: number, code: string, title: string, detail?: string): Response {
  return HttpResponse.json({ status, title, detail, code }, { status });
}

function loginBody(accessToken: string, refreshToken: string) {
  return {
    userId: USER.userId,
    email: USER.email,
    accessToken,
    tokenType: 'Bearer',
    expiresIn: 900,
    refreshToken,
    refreshExpiresIn: 2_592_000,
  };
}

export const handlers = [
  http.post(`${API_BASE}/auth/login`, async ({ request }) => {
    const body = (await request.json()) as { email?: string; password?: string };
    if (body.email === USER.email && body.password === PASSWORD) {
      return HttpResponse.json(loginBody(ACCESS_TOKEN, REFRESH_TOKEN));
    }
    return problem(401, 'INVALID_CREDENTIALS', 'Unauthorized', '邮箱或密码错误');
  }),

  http.post(`${API_BASE}/auth/refresh`, async ({ request }) => {
    const body = (await request.json()) as { refreshToken?: string };
    if (body.refreshToken === REFRESH_TOKEN) {
      return HttpResponse.json({
        accessToken: ROTATED_ACCESS_TOKEN,
        tokenType: 'Bearer',
        expiresIn: 900,
        refreshToken: ROTATED_REFRESH_TOKEN,
        refreshExpiresIn: 2_592_000,
      });
    }
    if (body.refreshToken === ROTATED_REFRESH_TOKEN) {
      return HttpResponse.json({
        accessToken: 'access-3',
        tokenType: 'Bearer',
        expiresIn: 900,
        refreshToken: 'refresh-3',
        refreshExpiresIn: 2_592_000,
      });
    }
    return problem(401, 'INVALID_REFRESH_TOKEN', 'Unauthorized');
  }),

  http.post(`${API_BASE}/auth/logout`, () => new HttpResponse(null, { status: 204 })),

  http.post(`${API_BASE}/auth/register`, () =>
    HttpResponse.json(
      { message: 'If the request can be processed, further instructions will be provided.' },
      { status: 202 },
    ),
  ),

  http.post(`${API_BASE}/auth/verify-email`, async ({ request }) => {
    const body = (await request.json()) as { token?: string };
    if (body.token === 'good-token') return new HttpResponse(null, { status: 204 });
    return problem(400, 'INVALID_EMAIL_VERIFICATION_TOKEN', 'Bad Request', '验证令牌无效或已过期');
  }),

  http.post(`${API_BASE}/auth/resend-verification`, async ({ request }) => {
    const body = (await request.json()) as { email?: string };
    if (body.email === 'limited@example.com') {
      return problem(503, 'RATE_LIMIT_SERVICE_UNAVAILABLE', 'Service Unavailable');
    }
    return HttpResponse.json(
      { message: 'If the request can be processed, further instructions will be provided.' },
      { status: 202 },
    );
  }),

  http.get(`${API_BASE}/auth/me`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    return HttpResponse.json({
      userId: USER.userId,
      email: USER.email,
      tokenType: 'Bearer',
      authenticated: true,
    });
  }),

  http.get(`${API_BASE}/workspaces`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    return HttpResponse.json(WORKSPACES);
  }),

  http.post(`${API_BASE}/workspaces`, async ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    const body = (await request.json()) as { name?: string };
    const name = (body.name ?? '').trim();
    if (name.length === 0) return problem(400, 'VALIDATION_FAILED', 'Bad Request');
    return HttpResponse.json(
      { id: 'ws-3', name, slug: 'new-workspace', status: 'ACTIVE' },
      { status: 201 },
    );
  }),

  // 具体 ws 的 G1 权限上下文（先于通用 :ws 匹配）
  http.get(`${API_BASE}/workspaces/ws-1/me`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    return HttpResponse.json({
      workspaceId: 'ws-1',
      membershipStatus: 'ACTIVE',
      roleCodes: ['OWNER'],
      permissions: OWNER_PERMISSIONS,
    });
  }),

  http.get(`${API_BASE}/workspaces/ws-2/me`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    return HttpResponse.json({
      workspaceId: 'ws-2',
      membershipStatus: 'ACTIVE',
      roleCodes: ['MEMBER'],
      permissions: MEMBER_PERMISSIONS,
    });
  }),

  http.get(`${API_BASE}/workspaces/ws-3/me`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    return HttpResponse.json({
      workspaceId: 'ws-3',
      membershipStatus: 'ACTIVE',
      roleCodes: ['OWNER'],
      permissions: OWNER_PERMISSIONS,
    });
  }),

  // 其它/未知 ws：统一 403（不泄露存在性）
  http.get(`${API_BASE}/workspaces/:ws/me`, ({ request }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED', 'Unauthorized');
    return problem(403, 'WORKSPACE_ACCESS_DENIED', 'Forbidden');
  }),

  // 4.3 Affiliate（F2）：networks / accounts / credentials / programs / offers / commission rules
  ...affiliateHandlers,

  // 4.4 Campaign（F3）：campaigns / ad-groups / launch-tasks / tracking-links / placements / traffic-sources / traffic-source-accounts
  ...campaignHandlers,

  // 4.6 Tracking（F4）：conversions / status-history / rematch / reconciliation / webhook-token
  ...trackingHandlers,

  // 4.1/4.2 成员 / 邀请 / 审计（F4 后）
  ...settingsHandlers,

  // 4.10 Analytics（F5 概览 v1：freshness / refresh-runs / refresh / settings）
  ...analyticsHandlers,
];
