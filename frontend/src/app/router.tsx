import { Navigate, createBrowserRouter, useParams, type RouteObject } from 'react-router';

// 注：main.tsx 用 `react-router/dom` 的 RouterProvider（浏览器集成）；测试用 `react-router` 的 RouterProvider
//（同一模块实例，避免 node 条件解析到不同构建导致 Router context 丢失）。
import { AppShell } from '@/components/layout/AppShell';
import { RequirePermission } from '@/components/RequirePermission';
import { AffiliateLayout } from '@/features/affiliate/AffiliateLayout';
import { WorkspaceGate } from '@/features/workspace/WorkspaceGate';
import { AffiliateNetworksPage } from '@/pages/affiliate/AffiliateNetworksPage';
import { CommissionRuleDetailPage } from '@/pages/affiliate/CommissionRuleDetailPage';
import { CommissionRulesPage } from '@/pages/affiliate/CommissionRulesPage';
import { NetworkAccountDetailPage } from '@/pages/affiliate/NetworkAccountDetailPage';
import { NetworkAccountsPage } from '@/pages/affiliate/NetworkAccountsPage';
import { OfferLayout } from '@/pages/affiliate/OfferLayout';
import { OfferOverviewPage } from '@/pages/affiliate/OfferOverviewPage';
import { OffersPage } from '@/pages/affiliate/OffersPage';
import { ProgramDetailPage } from '@/pages/affiliate/ProgramDetailPage';
import { ProgramsPage } from '@/pages/affiliate/ProgramsPage';
import { CampaignCreatePage } from '@/pages/campaigns/CampaignCreatePage';
import { CampaignLayout } from '@/pages/campaigns/CampaignLayout';
import { CampaignsPage } from '@/pages/campaigns/CampaignsPage';
import { AnalyticsLayout } from '@/pages/analytics/AnalyticsLayout';
import { AnalyticsOverviewPage } from '@/pages/analytics/AnalyticsOverviewPage';
import { AnalyticsExportsPage } from '@/pages/analytics/AnalyticsExportsPage';
import { AnalyticsPerformancePage } from '@/pages/analytics/AnalyticsPerformancePage';
import { AnalyticsRevenuePage } from '@/pages/analytics/AnalyticsRevenuePage';
import { CommissionAsOfPage } from '@/pages/commission/CommissionAsOfPage';
import { CommissionLayout } from '@/pages/commission/CommissionLayout';
import { ChooseWorkspacePage } from '@/pages/ChooseWorkspacePage';
import { ForbiddenPage } from '@/pages/ForbiddenPage';
import { LoginPage } from '@/pages/LoginPage';
import { ModulePlaceholderPage } from '@/pages/ModulePlaceholderPage';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { RegisterPage } from '@/pages/RegisterPage';
import { InviteAcceptPage } from '@/pages/InviteAcceptPage';
import { SettingsLayout } from '@/pages/SettingsPage';
import { AuditPage } from '@/pages/settings/AuditPage';
import { IntegrationsPage } from '@/pages/settings/IntegrationsPage';
import { InvitationsPage } from '@/pages/settings/InvitationsPage';
import { MembersPage } from '@/pages/settings/MembersPage';
import { ProfilePage } from '@/pages/settings/ProfilePage';
import { WorkspacePage } from '@/pages/settings/WorkspacePage';
import { ConversionDetailPage } from '@/pages/tracking/ConversionDetailPage';
import { ConversionsPage } from '@/pages/tracking/ConversionsPage';
import { ReconciliationPage } from '@/pages/tracking/ReconciliationPage';
import { TrackingLayout } from '@/pages/tracking/TrackingLayout';
import { TrackingSyncPage } from '@/pages/tracking/TrackingSyncPage';
import { VerifyEmailPage } from '@/pages/VerifyEmailPage';
import { WorkspaceHomePage } from '@/pages/WorkspaceHomePage';
import { PublicOnly, RequireAuth } from './guards';
import { HomeRedirect } from './HomeRedirect';
import { RootLayout } from './RootLayout';

/** 旧路径型 Tab 链接（兼容重定向）→ 设计 §4.2 的查询参数型 `?tab=`。 */
function LegacyTabRedirect({ tab }: { tab: string }) {
  const { ws = '', campaignId = '' } = useParams<{ ws: string; campaignId: string }>();
  return <Navigate to={`/w/${ws}/campaigns/${campaignId}?tab=${tab}`} replace />;
}

/** 旧设置子路径 → 集成与流量源（带锚点；绝对路径，保证重定向目标稳定）。 */
function LegacySettingsRedirect({ anchor }: { anchor: string }) {
  const { ws = '' } = useParams<{ ws: string }>();
  return <Navigate to={`/w/${ws}/settings/integrations#${anchor}`} replace />;
}

/**
 * 路由表（设计 §4.2 的 Phase A 子集）：
 * - 根布局：启动恢复会话（restoreSession）+ 会话结束全局处理；
 * - 匿名：/login、/register、/verify-email；其余重定向 /login?next=；
 * - 已登录：/choose-workspace、/w/:ws/**（权限上下文 + AppShell + 权限门控）；
 * - 首跑清单：`/w/:ws`（= Dashboard；`/w/:ws/dashboard` 同页）；
 * - Campaign：`/campaigns`、`/campaigns/new`（campaigns:manage）、`/campaigns/:id?tab=`（路径型 Tab 仅兼容重定向）；
 * - 设置：`/settings`、`/settings/integrations`（流量源与流量源账号；旧路径重定向带锚点）。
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
      { path: 'invite/:token', element: <InviteAcceptPage /> },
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
              { path: 'dashboard', element: <WorkspaceHomePage /> },
              {
                path: 'affiliate',
                element: (
                  <RequirePermission permission="affiliate:read">
                    <AffiliateLayout />
                  </RequirePermission>
                ),
                children: [
                  { index: true, element: <Navigate to="networks" replace /> },
                  { path: 'networks', element: <AffiliateNetworksPage /> },
                  { path: 'accounts', element: <NetworkAccountsPage /> },
                  { path: 'accounts/:accountId', element: <NetworkAccountDetailPage /> },
                  { path: 'programs', element: <ProgramsPage /> },
                  { path: 'programs/:programId', element: <ProgramDetailPage /> },
                  { path: 'offers', element: <OffersPage /> },
                  {
                    path: 'offers/:offerId',
                    element: <OfferLayout />,
                    children: [
                      { index: true, element: <OfferOverviewPage /> },
                      { path: 'commission-rules', element: <CommissionRulesPage /> },
                    ],
                  },
                  { path: 'commission-rules/:ruleId', element: <CommissionRuleDetailPage /> },
                ],
              },
              {
                path: 'campaigns',
                element: (
                  <RequirePermission permission="campaigns:read">
                    <CampaignsPage />
                  </RequirePermission>
                ),
              },
              {
                path: 'campaigns/new',
                element: (
                  <RequirePermission permission="campaigns:manage">
                    <CampaignCreatePage />
                  </RequirePermission>
                ),
              },
              {
                path: 'campaigns/:campaignId',
                element: (
                  <RequirePermission permission="campaigns:read">
                    <CampaignLayout />
                  </RequirePermission>
                ),
              },
              // 旧路径型 Tab 仅作兼容重定向（对外/首跑清单用 ?tab=）
              {
                path: 'campaigns/:campaignId/ad-groups',
                element: <LegacyTabRedirect tab="ad-groups" />,
              },
              {
                path: 'campaigns/:campaignId/launch-tasks',
                element: <LegacyTabRedirect tab="launch-tasks" />,
              },
              {
                path: 'campaigns/:campaignId/tracking-links',
                element: <LegacyTabRedirect tab="tracking-links" />,
              },
              {
                path: 'campaigns/:campaignId/placements',
                element: <LegacyTabRedirect tab="placements" />,
              },
              {
                path: 'campaigns/:campaignId/mappings',
                element: <LegacyTabRedirect tab="mappings" />,
              },
              {
                path: 'tracking',
                element: (
                  <RequirePermission permission="tracking:read">
                    <TrackingLayout />
                  </RequirePermission>
                ),
                children: [
                  { index: true, element: <Navigate to="conversions" replace /> },
                  { path: 'conversions', element: <ConversionsPage /> },
                  { path: 'conversions/:conversionId', element: <ConversionDetailPage /> },
                  { path: 'reconciliation', element: <ReconciliationPage /> },
                  { path: 'sync', element: <TrackingSyncPage /> },
                ],
              },
              {
                path: 'commission',
                element: (
                  <RequirePermission permission="commission:read">
                    <CommissionLayout />
                  </RequirePermission>
                ),
                children: [
                  { index: true, element: <Navigate to="transactions" replace /> },
                  {
                    path: 'transactions',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.transactions.title"
                        descriptionKey="commission.ph.transactions.desc"
                      />
                    ),
                  },
                  {
                    path: 'facts',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.facts.title"
                        descriptionKey="commission.ph.facts.desc"
                      />
                    ),
                  },
                  {
                    path: 'settlements',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.settlements.title"
                        descriptionKey="commission.ph.settlements.desc"
                      />
                    ),
                  },
                  {
                    path: 'settlements/:settlementId',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.settlementDetail.title"
                        descriptionKey="commission.ph.settlementDetail.desc"
                      />
                    ),
                  },
                  {
                    path: 'adjustments',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.adjustments.title"
                        descriptionKey="commission.ph.adjustments.desc"
                      />
                    ),
                  },
                  { path: 'as-of', element: <CommissionAsOfPage /> },
                  {
                    path: 'reconciliations',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.reconciliations.title"
                        descriptionKey="commission.ph.reconciliations.desc"
                      />
                    ),
                  },
                ],
              },
              {
                path: 'analytics',
                element: (
                  <RequirePermission permission="analytics:read">
                    <AnalyticsLayout />
                  </RequirePermission>
                ),
                children: [
                  { index: true, element: <Navigate to="overview" replace /> },
                  { path: 'overview', element: <AnalyticsOverviewPage /> },
                  { path: 'performance', element: <AnalyticsPerformancePage /> },
                  { path: 'revenue', element: <AnalyticsRevenuePage /> },
                  {
                    path: 'anomalies',
                    element: (
                      <ModulePlaceholderPage
                        titleKey="commission.ph.anomaly.title"
                        descriptionKey="commission.ph.anomaly.desc"
                      />
                    ),
                  },
                  {
                    path: 'exports',
                    element: (
                      <RequirePermission permission="analytics:export">
                        <AnalyticsExportsPage />
                      </RequirePermission>
                    ),
                  },
                ],
              },
              {
                path: 'settings',
                element: <SettingsLayout />,
                children: [
                  { index: true, element: <Navigate to="profile" replace /> },
                  { path: 'profile', element: <ProfilePage /> },
                  {
                    path: 'members',
                    element: (
                      <RequirePermission permission="members:read">
                        <MembersPage />
                      </RequirePermission>
                    ),
                  },
                  {
                    path: 'invitations',
                    element: (
                      <RequirePermission permission="members:invite">
                        <InvitationsPage />
                      </RequirePermission>
                    ),
                  },
                  {
                    path: 'workspace',
                    element: (
                      <RequirePermission permission="workspace:read">
                        <WorkspacePage />
                      </RequirePermission>
                    ),
                  },
                  {
                    path: 'audit',
                    element: (
                      <RequirePermission permission="audit:read">
                        <AuditPage />
                      </RequirePermission>
                    ),
                  },
                  {
                    path: 'integrations',
                    element: (
                      <RequirePermission permission="campaigns:read">
                        <IntegrationsPage />
                      </RequirePermission>
                    ),
                  },
                ],
              },
              // 旧设置子路径 → 集成与流量源（带锚点）
              {
                path: 'settings/traffic-sources',
                element: <LegacySettingsRedirect anchor="traffic-sources" />,
              },
              {
                path: 'settings/traffic-source-accounts',
                element: <LegacySettingsRedirect anchor="traffic-source-accounts" />,
              },
              {
                path: 'settings/webhook-tokens',
                element: <LegacySettingsRedirect anchor="webhook-tokens" />,
              },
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
