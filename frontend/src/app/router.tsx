import { Navigate, createBrowserRouter, type RouteObject } from 'react-router';
import { AppShell } from '@/components/layout/AppShell';
import { ForbiddenPage } from '@/pages/ForbiddenPage';
import { LoginPlaceholderPage } from '@/pages/LoginPlaceholderPage';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { WorkspaceHomePlaceholderPage } from '@/pages/WorkspaceHomePlaceholderPage';

/**
 * F0 路由骨架：
 * - /login（占位）、/forbidden（403）、*（404）、/w/:ws（AppShell 布局占位）；
 * - 匿名守卫、工作区选择/切换、权限门控（G1）在 F1 接入后启用。
 */
export const appRoutes: RouteObject[] = [
  { path: '/', element: <Navigate to="/login" replace /> },
  { path: '/login', element: <LoginPlaceholderPage /> },
  { path: '/forbidden', element: <ForbiddenPage /> },
  {
    path: '/w/:ws',
    element: <AppShell />,
    children: [{ index: true, element: <WorkspaceHomePlaceholderPage /> }],
  },
  { path: '*', element: <NotFoundPage /> },
];

export function createAppRouter() {
  return createBrowserRouter(appRoutes);
}
