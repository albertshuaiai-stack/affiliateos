import type { ReactNode } from 'react';
import { useCan } from '@/features/workspace/workspace-context';
import { ForbiddenPage } from '@/pages/ForbiddenPage';

/**
 * 路由级权限门控（UI 可见性）：无权限 → 403 页面（不隐藏 403，方便解释；不泄露资源是否存在）。
 * 权限码来自 G1 permissions[]；后端仍是唯一授权者。
 */
export function RequirePermission({
  permission,
  children,
}: {
  permission: string;
  children: ReactNode;
}) {
  const can = useCan(permission);
  if (!can) return <ForbiddenPage embedded />;
  return <>{children}</>;
}
