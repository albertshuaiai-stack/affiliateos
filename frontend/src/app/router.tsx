import { createBrowserRouter, type RouteObject } from 'react-router';

// 注：main.tsx 用 `react-router/dom` 的 RouterProvider（浏览器集成）；测试用 `react-router` 的 RouterProvider
//（同一模块实例，避免 node 条件解析到不同构建导致 Router context 丢失）。
import { AppShell } from '@/components/layout/AppShell';
import { RequirePermission } from '@/components/RequirePermission';
import { WorkspaceGate } from '@/features/workspace/WorkspaceGate';
import { ChooseWorkspacePage } from '@/pages/ChooseWorkspacePage';
import { ForbiddenPage } from '@/pages/ForbiddenPage';
import { LoginPage } from '@/pages/LoginPage';
import { ModulePlaceholderPage } from '@/pages/ModulePlaceholderPage';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { RegisterPage } from '@/pages/RegisterPage';
import { SettingsPage } from '@/pages/SettingsPage';
import { VerifyEmailPage } from '@/pages/VerifyEmailPage';
import { WorkspaceHomePage } from '@/pages/WorkspaceHomePage';
import { PublicOnly, RequireAuth } from './guards';
import { HomeRedirect } from './HomeRedirect';
import { RootLayout } from './RootLayout';

/**
 * F1 路由表（设计 §4.2 的 Phase A 子集）：
 * - 根布局：启动恢复会话（restoreSession）+ 会话结束全局处理；
 * - 匿名：/login、/register、/verify-email；其余重定向 /login?next=；
 * - 已登录：/choose-workspace、/w/:ws/**（G1 权限上下文 + AppShell + 权限门控）；
 * - F2–F5 的业务模块当前为占位页（RequirePermission 门控，无权限 → 403）。
 */
export const appRoutes: RouteObject[] = [
  {
    element: <RootLayout />,
    children: [
      {
        index: true,
        element: (
          <RequireAuth>
            <HomeRedirect />
          </RequireAuth>
        ),
      },
      { path: 'login', element: <LoginPage /> },
      {
        path: 'register',
        element: (
          <PublicOnly>
            <RegisterPage />
          </PublicOnly>
        ),
      },
      { path: 'verify-email', element: <VerifyEmailPage /> },
      { path: 'forbidden', element: <ForbiddenPage /> },
      {
        path: 'choose-workspace',
        element: (
          <RequireAuth>
            <ChooseWorkspacePage />
          </RequireAuth>
        ),
      },
      {
        path: 'w/:ws',
        element: (
          <RequireAuth>
            <WorkspaceGate />
          </RequireAuth>
        ),
        children: [
          {
            element: <AppShell />,
            children: [
              { index: true, element: <WorkspaceHomePage /> },
              {
                path: 'affiliate',
                element: (
                  <RequirePermission permission="affiliate:read">
                    <ModulePlaceholderPage
                      title="Affiliate"
                      description="平台 / 平台账号 / Program / Offer / 佣金规则页面将在 F2 接入（4.3）。"
                    />
                  </RequirePermission>
                ),
              },
              {
                path: 'campaigns',
                element: (
                  <RequirePermission permission="campaigns:read">
                    <ModulePlaceholderPage
                      title="Campaigns"
                      description="Campaign / 广告组 / Launch Task / Tracking Link / Placement 页面将在 F3 接入（4.4）。"
                    />
                  </RequirePermission>
                ),
              },
              {
                path: 'tracking',
                element: (
                  <RequirePermission permission="tracking:read">
                    <ModulePlaceholderPage
                      title="Tracking"
                      description="转化 / 同步与日完整性 / 对账页面将在 F4 接入（4.6.4 查询接口就绪后）。"
                    />
                  </RequirePermission>
                ),
              },
              {
                path: 'commission',
                element: (
                  <RequirePermission permission="commission:read">
                    <ModulePlaceholderPage
                      title="Commission"
                      description="佣金分录 / 结算 / 调整 / as-of 页面将在 F5 接入（4.7 接口就绪后；R3-02 门禁）。"
                    />
                  </RequirePermission>
                ),
              },
              {
                path: 'analytics',
                element: (
                  <RequirePermission permission="analytics:read">
                    <ModulePlaceholderPage
                      title="Analytics"
                      description="Dashboard / 指标 / 导出页面将在 F5 接入（4.10 接口就绪后；R3-05 门禁）。"
                    />
                  </RequirePermission>
                ),
              },
              { path: 'settings', element: <SettingsPage /> },
            ],
          },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

export function createAppRouter() {
  return createBrowserRouter(appRoutes);
}
