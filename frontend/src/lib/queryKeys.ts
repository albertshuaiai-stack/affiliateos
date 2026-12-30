/**
 * TanStack Query key 约定（设计 §4.1 / P1-1）：
 * 所有 workspace 作用域的数据都以 `['ws', workspaceId, ...]` 开头，
 * 切换工作区时可按前缀清除旧 ws 缓存，绝不跨 ws 复用。
 */
export function wsKey(workspaceId: string, ...parts: readonly unknown[]) {
  return ['ws', workspaceId, ...parts] as const;
}

export const queryKeys = {
  /** 某 ws 下的全部缓存前缀（切换 ws 时 removeQueries 用） */
  workspace: (workspaceId: string) => wsKey(workspaceId),
  /** G1 权限上下文：GET /workspaces/{ws}/me（F1 接入） */
  me: (workspaceId: string) => wsKey(workspaceId, 'me'),
  /** 工作区列表（非 ws 作用域） */
  workspaces: () => ['workspaces'] as const,
  /** 当前登录用户（GET /auth/me；非 ws 作用域） */
  authMe: () => ['auth', 'me'] as const,
} as const;
