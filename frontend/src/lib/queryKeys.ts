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
  /** 4.3 Affiliate（F2）——全部以 ['ws', workspaceId, 'affiliate', ...] 开头，切 ws 时按 ['ws', id] 整体清除 */
  affiliate: {
    all: (workspaceId: string) => wsKey(workspaceId, 'affiliate'),
    networks: (workspaceId: string, status = '') =>
      wsKey(workspaceId, 'affiliate', 'networks', status),
    networkAccounts: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'affiliate', 'network-accounts', 'list', params),
    networkAccount: (workspaceId: string, accountId: string) =>
      wsKey(workspaceId, 'affiliate', 'network-accounts', 'detail', accountId),
    programs: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'affiliate', 'programs', 'list', params),
    program: (workspaceId: string, programId: string) =>
      wsKey(workspaceId, 'affiliate', 'programs', 'detail', programId),
    offers: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'affiliate', 'offers', 'list', params),
    offer: (workspaceId: string, offerId: string) =>
      wsKey(workspaceId, 'affiliate', 'offers', 'detail', offerId),
    commissionRules: (workspaceId: string, offerId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'affiliate', 'offers', offerId, 'commission-rules', 'list', params),
    commissionRule: (workspaceId: string, ruleId: string) =>
      wsKey(workspaceId, 'affiliate', 'commission-rules', 'detail', ruleId),
  },
  /** 4.4 Campaign（F3）——全部以 ['ws', workspaceId, 'campaigns' | 'traffic-sources' | 'traffic-source-accounts', ...] 开头 */
  campaigns: {
    all: (workspaceId: string) => wsKey(workspaceId, 'campaigns'),
    list: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'campaigns', 'list', params),
    detail: (workspaceId: string, campaignId: string) =>
      wsKey(workspaceId, 'campaigns', 'detail', campaignId),
    launchTasks: (workspaceId: string, campaignId: string) =>
      wsKey(workspaceId, 'campaigns', 'detail', campaignId, 'launch-tasks'),
    trackingLinks: (workspaceId: string, campaignId: string) =>
      wsKey(workspaceId, 'campaigns', 'detail', campaignId, 'tracking-links'),
    placements: (workspaceId: string, campaignId: string) =>
      wsKey(workspaceId, 'campaigns', 'detail', campaignId, 'placements'),
  },
  /** 4.6 Tracking（F4）——转化/对账（全部以 ['ws', workspaceId, 'tracking', ...] 开头） */
  tracking: {
    all: (workspaceId: string) => wsKey(workspaceId, 'tracking'),
    conversions: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'tracking', 'conversions', 'list', params),
    conversion: (workspaceId: string, conversionId: string) =>
      wsKey(workspaceId, 'tracking', 'conversions', 'detail', conversionId),
    reconciliation: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'tracking', 'reconciliation', 'list', params),
  },
  /** 4.1/4.2 成员与审计（F4 后）——全部以 ['ws', workspaceId, 'members' | 'audit', ...] 开头 */
  members: {
    all: (workspaceId: string) => wsKey(workspaceId, 'members'),
    list: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'members', 'list', params),
    detail: (workspaceId: string, userId: string) =>
      wsKey(workspaceId, 'members', 'detail', userId),
  },
  audit: {
    all: (workspaceId: string) => wsKey(workspaceId, 'audit'),
    list: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'audit', 'list', params),
  },
  /** 4.10 Analytics（F5 概览 v1：新鲜度/刷新记录/显示设置）——全部以 ['ws', workspaceId, 'analytics', ...] 开头 */
  analytics: {
    all: (workspaceId: string) => wsKey(workspaceId, 'analytics'),
    freshness: (workspaceId: string) => wsKey(workspaceId, 'analytics', 'freshness'),
    refreshRunsAll: (workspaceId: string) => wsKey(workspaceId, 'analytics', 'refresh-runs'),
    refreshRuns: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'analytics', 'refresh-runs', 'list', params),
    refreshRun: (workspaceId: string, runId: string) =>
      wsKey(workspaceId, 'analytics', 'refresh-runs', 'detail', runId),
    settings: (workspaceId: string) => wsKey(workspaceId, 'analytics', 'settings'),
    overview: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'analytics', 'overview', params),
    performance: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'analytics', 'performance', params),
    exportsAll: (workspaceId: string) => wsKey(workspaceId, 'analytics', 'exports'),
    exports: (workspaceId: string, params: Record<string, unknown>) =>
      wsKey(workspaceId, 'analytics', 'exports', 'list', params),
    exportJob: (workspaceId: string, exportId: string) =>
      wsKey(workspaceId, 'analytics', 'exports', 'detail', exportId),
  },
  trafficSources: (workspaceId: string) => wsKey(workspaceId, 'traffic-sources'),
  trafficSourceAccounts: (workspaceId: string) => wsKey(workspaceId, 'traffic-source-accounts'),
} as const;
