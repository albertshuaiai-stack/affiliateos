import { http, HttpResponse } from 'msw';
import type { AuditLog, InvitationCreated, Member } from '@/api/members';
import { API_BASE } from './base';

/**
 * 4.1/4.2 成员 / 邀请 / 审计契约 fixtures + handlers（形状对齐后端 membership/audit web as-built）：
 * - 角色 fixture：ws-1 = OWNER（members:read/manage、members:invite、roles:manage、audit:read）；ws-2 = MEMBER → 读成员/审计均 403；
 * - 成员：u-owner（OWNER，当前登录用户）、u-admin（ADMIN）、u-member（MEMBER）、u-suspended（SUSPENDED）、u-removed（REMOVED，默认不列出）；
 *   末位 OWNER 保护：移除/降级/暂停最后一名 ACTIVE OWNER → 409 LAST_OWNER_PROTECTION；
 * - 邀请：无列表接口（G9）→ 只做创建（token 一次性）/接受/撤销；接受后成为成员；
 * - 审计：3 条（成功 2 + 失败 1）；列表 Spring Data 形状；过滤 action/actorUserId/resourceType/resourceId/outcome/from/to。
 * 仅测试环境使用。
 */
const NOW = '2026-12-30T08:00:00Z';

const ROLE_NAMES: Record<string, string> = {
  OWNER: '所有者',
  ADMIN: '管理员',
  MEMBER: '成员',
};

function member(
  membershipId: string,
  userId: string,
  email: string,
  displayName: string,
  status: string,
  roleCodes: string[],
  joinedAt: string | null = NOW,
): Member {
  return {
    membershipId,
    userId,
    email,
    displayName,
    status,
    joinedAt,
    createdAt: joinedAt ?? NOW,
    roles: roleCodes.map((code) => ({ code, name: ROLE_NAMES[code] ?? code })),
  };
}

interface InvitationRecord {
  invitationId: string;
  email: string;
  token: string;
  expiresAt: string;
  status: string;
}

interface SettingsStore {
  members: Member[];
  invitations: InvitationRecord[];
  auditLogs: AuditLog[];
  seq: { member: number; invitation: number; token: number };
}

function seed(): SettingsStore {
  return {
    members: [
      member('m-owner', 'user-1', 'owner@example.com', 'Owner One', 'ACTIVE', ['OWNER', 'ADMIN']),
      member('m-admin', 'u-admin', 'admin@example.com', 'Admin Two', 'ACTIVE', ['ADMIN']),
      member('m-member', 'u-member', 'member@example.com', 'Member Three', 'ACTIVE', ['MEMBER']),
      member('m-suspended', 'u-suspended', 'suspended@example.com', 'Paused User', 'SUSPENDED', [
        'MEMBER',
      ]),
      member('m-removed', 'u-removed', 'removed@example.com', 'Removed User', 'REMOVED', [
        'MEMBER',
      ]),
    ],
    invitations: [],
    auditLogs: [
      {
        id: 'al-1',
        workspaceId: 'ws-1',
        actorUserId: 'user-1',
        actorType: 'USER',
        agentRunId: null,
        correlationId: 'corr-1',
        action: 'workspace.member.roles_updated',
        resourceType: 'membership',
        resourceId: 'm-admin',
        outcome: 'SUCCESS',
        ipAddress: '203.0.113.10',
        userAgent: 'vitest',
        metadata: { fromRoles: ['MEMBER'], toRoles: ['ADMIN'] },
        createdAt: '2026-12-29T10:00:00Z',
      },
      {
        id: 'al-2',
        workspaceId: 'ws-1',
        actorUserId: 'user-1',
        actorType: 'USER',
        agentRunId: null,
        correlationId: 'corr-2',
        action: 'workspace.invitation.created',
        resourceType: 'invitation',
        resourceId: 'inv-1',
        outcome: 'SUCCESS',
        ipAddress: '203.0.113.10',
        userAgent: 'vitest',
        metadata: { email: 'new@example.com' },
        createdAt: '2026-12-29T09:00:00Z',
      },
      {
        id: 'al-3',
        workspaceId: 'ws-1',
        actorUserId: null,
        actorType: 'ANONYMOUS',
        agentRunId: null,
        correlationId: 'corr-3',
        action: 'auth.login.failed',
        resourceType: 'user',
        resourceId: null,
        outcome: 'FAILURE',
        ipAddress: '203.0.113.9',
        userAgent: 'vitest',
        metadata: { reason: 'bad_credentials' },
        createdAt: '2026-12-28T09:00:00Z',
      },
    ],
    seq: { member: 6, invitation: 1, token: 1 },
  };
}

export const settingsStore: SettingsStore = seed();

export function resetSettingsStore(): void {
  const fresh = seed();
  settingsStore.members = fresh.members;
  settingsStore.invitations = fresh.invitations;
  settingsStore.auditLogs = fresh.auditLogs;
  settingsStore.seq = fresh.seq;
}

function isAuthed(request: Request): boolean {
  const header = request.headers.get('authorization') ?? '';
  return header === 'Bearer access-1' || header === 'Bearer access-2';
}

/** 角色 fixture：ws-1 = OWNER（members/roles/audit 权限齐全）；ws-2 = MEMBER → 403。 */
function isOwnerWs(ws: string | readonly string[] | undefined): boolean {
  return ws === 'ws-1';
}

function problem(status: number, code: string, detail?: string): Response {
  return HttpResponse.json({ status, title: 'Error', detail, code }, { status });
}

function activeOwners(): Member[] {
  return settingsStore.members.filter(
    (item) => item.status === 'ACTIVE' && item.roles.some((role) => role.code === 'OWNER'),
  );
}

function isLastOwner(target: Member): boolean {
  return (
    target.roles.some((role) => role.code === 'OWNER') &&
    target.status === 'ACTIVE' &&
    activeOwners().length <= 1
  );
}

export const settingsHandlers = [
  /* ---------------------------------------------------------------- members */

  http.get(`${API_BASE}/workspaces/:ws/members`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const url = new URL(request.url);
    const page = Number(url.searchParams.get('page') ?? '0');
    const size = Number(url.searchParams.get('size') ?? '20');
    const includeRemoved = url.searchParams.get('includeRemoved') === 'true';
    if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 100) {
      return problem(400, 'VALIDATION_FAILED', 'page/size is invalid');
    }
    const items = settingsStore.members.filter(
      (item) => includeRemoved || item.status !== 'REMOVED',
    );
    const start = page * size;
    return HttpResponse.json({
      content: items.slice(start, start + size),
      page,
      size,
      totalElements: items.length,
      totalPages: Math.max(1, Math.ceil(items.length / size)),
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/members/:userId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const target = settingsStore.members.find((item) => item.userId === params.userId);
    if (!target) return problem(404, 'WORKSPACE_MEMBER_NOT_FOUND');
    return HttpResponse.json(target);
  }),

  http.post(`${API_BASE}/workspaces/:ws/members/:userId/suspend`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const target = settingsStore.members.find((item) => item.userId === params.userId);
    if (!target) return problem(404, 'WORKSPACE_MEMBER_NOT_FOUND');
    if (target.status !== 'ACTIVE') return problem(409, 'INVALID_WORKSPACE_MEMBER_STATE');
    if (isLastOwner(target)) return problem(409, 'LAST_OWNER_PROTECTION');
    target.status = 'SUSPENDED';
    return HttpResponse.json(target);
  }),

  http.post(`${API_BASE}/workspaces/:ws/members/:userId/reactivate`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const target = settingsStore.members.find((item) => item.userId === params.userId);
    if (!target) return problem(404, 'WORKSPACE_MEMBER_NOT_FOUND');
    if (target.status !== 'SUSPENDED') return problem(409, 'INVALID_WORKSPACE_MEMBER_STATE');
    target.status = 'ACTIVE';
    return HttpResponse.json(target);
  }),

  http.post(`${API_BASE}/workspaces/:ws/members/:userId/remove`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const target = settingsStore.members.find((item) => item.userId === params.userId);
    if (!target) return problem(404, 'WORKSPACE_MEMBER_NOT_FOUND');
    if (target.status === 'REMOVED') return problem(409, 'INVALID_WORKSPACE_MEMBER_STATE');
    if (isLastOwner(target)) return problem(409, 'LAST_OWNER_PROTECTION');
    target.status = 'REMOVED';
    return HttpResponse.json(target);
  }),

  http.put(`${API_BASE}/workspaces/:ws/members/:userId/roles`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const target = settingsStore.members.find((item) => item.userId === params.userId);
    if (!target) return problem(404, 'WORKSPACE_MEMBER_NOT_FOUND');
    let body: { roleCodes?: string[] } = {};
    try {
      body = (await request.json()) as { roleCodes?: string[] };
    } catch {
      body = {};
    }
    const codes = Array.isArray(body.roleCodes) ? body.roleCodes : [];
    if (codes.length === 0 || codes.some((code) => !(code in ROLE_NAMES))) {
      return problem(400, 'VALIDATION_FAILED', 'roleCodes is invalid');
    }
    if (target.status === 'REMOVED') return problem(409, 'INVALID_WORKSPACE_MEMBER_STATE');
    const losingOwner =
      target.roles.some((role) => role.code === 'OWNER') && !codes.includes('OWNER');
    if (losingOwner && isLastOwner(target)) return problem(409, 'LAST_OWNER_PROTECTION');
    target.roles = [...new Set(codes)].map((code) => ({ code, name: ROLE_NAMES[code] ?? code }));
    return HttpResponse.json(target);
  }),

  /* ---------------------------------------------------------------- invitations */

  http.post(`${API_BASE}/workspaces/:ws/members/invitations`, async ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    let body: { email?: string } = {};
    try {
      body = (await request.json()) as { email?: string };
    } catch {
      body = {};
    }
    const email = (body.email ?? '').trim();
    if (email === '' || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 320) {
      return problem(400, 'VALIDATION_FAILED', 'email is invalid');
    }
    if (
      settingsStore.members.some(
        (item) => item.email.toLowerCase() === email.toLowerCase() && item.status === 'ACTIVE',
      )
    ) {
      return problem(409, 'DATA_CONFLICT', 'already a member');
    }
    const invitationId = `inv-${settingsStore.seq.invitation++}`;
    const token = `invtok-${settingsStore.seq.token}-${invitationId}`;
    const record: InvitationRecord = {
      invitationId,
      email,
      token,
      expiresAt: '2027-01-06T08:00:00Z',
      status: 'PENDING',
    };
    settingsStore.invitations.push(record);
    const created: InvitationCreated = {
      invitationId,
      token,
      expiresAt: record.expiresAt,
      status: record.status,
    };
    return HttpResponse.json(created, { status: 201 });
  }),

  http.post(
    `${API_BASE}/workspaces/:ws/members/invitations/accept`,
    async ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      let body: { token?: string } = {};
      try {
        body = (await request.json()) as { token?: string };
      } catch {
        body = {};
      }
      const token = (body.token ?? '').trim();
      const invitation = settingsStore.invitations.find((item) => item.token === token);
      if (!invitation || invitation.status !== 'PENDING') {
        return problem(404, 'WORKSPACE_MEMBER_INVITATION_NOT_AVAILABLE');
      }
      invitation.status = 'ACCEPTED';
      const created = member(
        `m-${settingsStore.seq.member++}`,
        `u-invited-${settingsStore.seq.member}`,
        invitation.email,
        invitation.email.split('@')[0] ?? 'Invited User',
        'ACTIVE',
        ['MEMBER'],
      );
      settingsStore.members.push(created);
      return HttpResponse.json(created);
    },
  ),

  http.post(
    `${API_BASE}/workspaces/:ws/members/invitations/:invitationId/revoke`,
    ({ request, params }) => {
      if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
      if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
      const invitation = settingsStore.invitations.find(
        (item) => item.invitationId === params.invitationId,
      );
      if (!invitation) return problem(404, 'WORKSPACE_MEMBER_INVITATION_NOT_FOUND');
      if (invitation.status !== 'PENDING') return problem(409, 'INVALID_INVITATION_STATE');
      invitation.status = 'REVOKED';
      return new HttpResponse(null, { status: 204 });
    },
  ),

  /* ---------------------------------------------------------------- audit */

  http.get(`${API_BASE}/workspaces/:ws/audit-logs`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const url = new URL(request.url);
    const action = url.searchParams.get('action');
    const actorUserId = url.searchParams.get('actorUserId');
    const resourceType = url.searchParams.get('resourceType');
    const resourceId = url.searchParams.get('resourceId');
    const outcome = url.searchParams.get('outcome');
    const from = url.searchParams.get('from');
    const to = url.searchParams.get('to');
    const page = Number(url.searchParams.get('page') ?? '0');
    const size = Number(url.searchParams.get('size') ?? '20');
    if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 100) {
      return problem(400, 'VALIDATION_FAILED', 'page/size is invalid');
    }
    const items = settingsStore.auditLogs.filter((item) => {
      if (action && item.action !== action) return false;
      if (actorUserId && item.actorUserId !== actorUserId) return false;
      if (resourceType && item.resourceType !== resourceType) return false;
      if (resourceId && item.resourceId !== resourceId) return false;
      if (outcome && item.outcome !== outcome) return false;
      if (from && item.createdAt < from) return false;
      if (to && item.createdAt > to) return false;
      return true;
    });
    const start = page * size;
    return HttpResponse.json({
      content: items.slice(start, start + size),
      page,
      size,
      totalElements: items.length,
      totalPages: Math.max(1, Math.ceil(items.length / size)),
    });
  }),

  http.get(`${API_BASE}/workspaces/:ws/audit-logs/:auditLogId`, ({ request, params }) => {
    if (!isAuthed(request)) return problem(401, 'UNAUTHENTICATED');
    if (!isOwnerWs(params.ws)) return problem(403, 'WORKSPACE_ACCESS_DENIED');
    const item = settingsStore.auditLogs.find((log) => log.id === params.auditLogId);
    if (!item) return problem(404, 'AUDIT_LOG_NOT_FOUND');
    return HttpResponse.json(item);
  }),
];
