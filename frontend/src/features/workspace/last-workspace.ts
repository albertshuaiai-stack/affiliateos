const LAST_WORKSPACE_KEY = 'ao.last-ws';

/** 记住最近访问的工作区（sessionStorage；设计 §4.2：最近 ws 存 sessionStorage）。 */
export function rememberWorkspace(workspaceId: string): void {
  try {
    sessionStorage.setItem(LAST_WORKSPACE_KEY, workspaceId);
  } catch {
    // 存储不可用时忽略（仅影响“最近工作区”便利性）
  }
}

export function getLastWorkspace(): string | null {
  try {
    return sessionStorage.getItem(LAST_WORKSPACE_KEY);
  } catch {
    return null;
  }
}
