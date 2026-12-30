import { fromSpringPage, type Page, type SpringPagedResponse } from './adapters';
import { apiRequest } from './client';

/**
 * 4.1/4.2 成员 / 邀请 / 审计 API（as-built @ main 416ed75）：
 * - 成员：GET /workspaces/{ws}/members（page 0 起、size 1–100、includeRemoved；角色/状态/邮箱）；
 *   GET /members/{userId}；POST /members/{userId}/{suspend|reactivate|remove}；PUT /members/{userId}/roles（全量替换 roleCodes）；
 * - 邀请：POST /members/invitations（body {email} → 201 {invitationId, token, expiresAt, status}，token 仅此时返回）；
 *   POST /members/invitations/accept（body {token} → 成员）；POST /members/invitations/{invitationId}/revoke（204）；
 *   **无邀请列表/重发接口**（G9）→ 页面不做列表；
 * - 审计：GET /workspaces/{ws}/audit-logs（action/actorUserId/resourceType/resourceId/outcome/from/to/page/size；from/to 为 ISO-8601 Instant；
 *   响应 Spring Data 形状）；GET /audit-logs/{auditLogId}；读需 audit:read。
 * 权限：读成员 members:read；写成员 members:manage；角色 roles:manage；邀请 members:invite。
 */

export interface MemberRole {
  code: string;
  name: string;
}

export interface Member {
  membershipId: string;
  userId: string;
  email: string;
  displayName: string;
  status: string;
  joinedAt: string | null;
  createdAt: string;
  roles: MemberRole[];
}

export interface MemberListParams {
  page?: number;
  size?: number;
  includeRemoved?: boolean;
}

export interface InvitationCreated {
  invitationId: string;
  token: string;
  expiresAt: string;
  status: string;
}

export interface AuditLog {
  id: string;
  workspaceId: string;
  actorUserId: string | null;
  actorType: string | null;
  agentRunId: string | null;
  correlationId: string | null;
  action: string;
  resourceType: string | null;
  resourceId: string | null;
  outcome: string | null;
  ipAddress: string | null;
  userAgent: string | null;
  metadata: Record<string, unknown> | null;
  createdAt: string;
}

export interface AuditListParams {
  action?: string;
  actorUserId?: string;
  resourceType?: string;
  resourceId?: string;
  outcome?: string;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
}

function scope(workspaceId: string): string {
  return `/workspaces/${encodeURIComponent(workspaceId)}`;
}

function queryString(params: Record<string, string | number | boolean | undefined | null>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue;
    search.set(key, String(value));
  }
  const text = search.toString();
  return text === '' ? '' : `?${text}`;
}

/* ---------------------------------------------------------------- members */

export async function listMembers(
  workspaceId: string,
  params: MemberListParams = {},
): Promise<Page<Member>> {
  const response = await apiRequest<SpringPagedResponse<Member>>(
    `${scope(workspaceId)}/members${queryString({
      page: params.page,
      size: params.size,
      includeRemoved: params.includeRemoved ? true : undefined,
    })}`,
  );
  return fromSpringPage(response);
}

export function getMember(workspaceId: string, userId: string): Promise<Member> {
  return apiRequest<Member>(`${scope(workspaceId)}/members/${encodeURIComponent(userId)}`);
}

export function suspendMember(workspaceId: string, userId: string): Promise<Member> {
  return apiRequest<Member>(`${scope(workspaceId)}/members/${encodeURIComponent(userId)}/suspend`, {
    method: 'POST',
  });
}

export function reactivateMember(workspaceId: string, userId: string): Promise<Member> {
  return apiRequest<Member>(
    `${scope(workspaceId)}/members/${encodeURIComponent(userId)}/reactivate`,
    { method: 'POST' },
  );
}

/** 移除成员（不可恢复；后端末位所有者保护 → 409 LAST_OWNER_PROTECTION）。 */
export function removeMember(workspaceId: string, userId: string): Promise<Member> {
  return apiRequest<Member>(`${scope(workspaceId)}/members/${encodeURIComponent(userId)}/remove`, {
    method: 'POST',
  });
}

/** 角色全量替换（至少 1 个角色）。 */
export function updateMemberRoles(
  workspaceId: string,
  userId: string,
  roleCodes: string[],
): Promise<Member> {
  return apiRequest<Member>(`${scope(workspaceId)}/members/${encodeURIComponent(userId)}/roles`, {
    method: 'PUT',
    body: { roleCodes },
  });
}

/* ---------------------------------------------------------------- invitations */

export function createInvitation(workspaceId: string, email: string): Promise<InvitationCreated> {
  return apiRequest<InvitationCreated>(`${scope(workspaceId)}/members/invitations`, {
    method: 'POST',
    body: { email },
  });
}

export function acceptInvitation(workspaceId: string, token: string): Promise<Member> {
  return apiRequest<Member>(`${scope(workspaceId)}/members/invitations/accept`, {
    method: 'POST',
    body: { token },
  });
}

export function revokeInvitation(workspaceId: string, invitationId: string): Promise<void> {
  return apiRequest<void>(
    `${scope(workspaceId)}/members/invitations/${encodeURIComponent(invitationId)}/revoke`,
    { method: 'POST' },
  );
}

/* ---------------------------------------------------------------- audit */

export async function listAuditLogs(
  workspaceId: string,
  params: AuditListParams = {},
): Promise<Page<AuditLog>> {
  const response = await apiRequest<SpringPagedResponse<AuditLog>>(
    `${scope(workspaceId)}/audit-logs${queryString({ ...params })}`,
  );
  return fromSpringPage(response);
}

export function getAuditLog(workspaceId: string, auditLogId: string): Promise<AuditLog> {
  return apiRequest<AuditLog>(`${scope(workspaceId)}/audit-logs/${encodeURIComponent(auditLogId)}`);
}
