import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import { buildLoginPath, sanitizeNextPath } from '@/lib/navigation';
import { useSession } from './useSession';

/**
 * 需要登录的路由守卫：未登录 → /login?next=<当前站内路径>。
 * 会话过期（endReason=refresh-failed）时带 state.sessionExpired，登录页显示“会话已过期”提示。
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const session = useSession();
  const location = useLocation();
  if (!session.accessToken) {
    const next = sanitizeNextPath(location.pathname + location.search);
    return <Navigate to={buildLoginPath(next)} replace />;
  }
  return <>{children}</>;
}

/** 仅匿名访问的页面（注册页等）：已登录直接回首页（登录页自行处理提交中的跳转，避免与 next 竞争）。 */
export function PublicOnly({ children }: { children: ReactNode }) {
  const session = useSession();
  if (session.accessToken) return <Navigate to="/" replace />;
  return <>{children}</>;
}
