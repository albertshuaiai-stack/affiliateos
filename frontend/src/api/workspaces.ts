import { apiRequest } from './client';

/** GET /api/v1/workspaces 的列表项（后端 WorkspaceResponse：{id,name,slug,status}，返回数组） */
export interface WorkspaceSummary {
  id: string;
  name: string;
  slug: string;
  status: string;
}

/**
 * G1 权限上下文（前端设计 v1.1 §7.3 / P0-01；P0-01 定稿，后端由小合提供）：
 * GET /api/v1/workspaces/{ws}/me → { workspaceId, membershipStatus, roleCodes[], permissions[] }
 * 前端只做 UI 可见性；permissions[] 是生效权限码，**不做角色→权限映射**。
 */
export interface WorkspaceMe {
  workspaceId: string;
  membershipStatus: string;
  roleCodes: string[];
  permissions: string[];
}

export function listWorkspaces(): Promise<WorkspaceSummary[]> {
  return apiRequest<WorkspaceSummary[]>('/workspaces');
}

export function createWorkspace(name: string): Promise<WorkspaceSummary> {
  return apiRequest<WorkspaceSummary>('/workspaces', { method: 'POST', body: { name } });
}

export function getWorkspaceMe(workspaceId: string): Promise<WorkspaceMe> {
  return apiRequest<WorkspaceMe>(`/workspaces/${encodeURIComponent(workspaceId)}/me`);
}
