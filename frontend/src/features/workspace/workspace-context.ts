import { createContext, useContext } from 'react';
import type { WorkspaceMe } from '@/api/workspaces';

const EMPTY_PERMISSIONS: readonly string[] = [];

/** 当前工作区的 G1 权限上下文（由 WorkspaceGate 加载后提供）。 */
export const WorkspaceMeContext = createContext<WorkspaceMe | null>(null);

/** 必须在 WorkspaceGate 内使用；上下文缺失属于接线错误（不静默降级为“有权限”）。 */
export function useWorkspaceMe(): WorkspaceMe {
  const me = useContext(WorkspaceMeContext);
  if (!me) {
    throw new Error('useWorkspaceMe must be used inside WorkspaceGate');
  }
  return me;
}

/** 当前生效权限码（来自 G1 permissions[]；前端不维护角色→权限映射）。 */
export function usePermissions(): readonly string[] {
  const me = useContext(WorkspaceMeContext);
  return me?.permissions ?? EMPTY_PERMISSIONS;
}

/** UI 可见性判断（设计 §1.3）；仅用于展示，后端仍是唯一授权者。 */
export function useCan(permission: string): boolean {
  const permissions = usePermissions();
  return permissions.includes(permission);
}
