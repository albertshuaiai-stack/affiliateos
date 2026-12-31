import { Link, useParams } from 'react-router';
import { useQueries, useQuery } from '@tanstack/react-query';
import { listNetworkAccounts, listOffers } from '@/api/affiliate';
import { listCampaigns, listLaunchTasks, listTrafficSourceAccounts } from '@/api/campaigns';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import {
  FIRST_RUN_STEPS,
  evaluateFirstRun,
  type FirstRunStepKey,
  type FirstRunStepState,
} from './firstRun';

const STATE_KEYS: Record<FirstRunStepState, MessageKey> = {
  done: 'firstRun.state.done',
  todo: 'firstRun.state.todo',
  pending: 'firstRun.state.pending',
  error: 'firstRun.state.error',
};

/**
 * 首跑清单 5 步进度卡（Dashboard 顶部；小产 v0.3 / 设计 §4.2）：
 * - 可见：affiliate:read + campaigns:read；按钮仅 campaigns:manage（只读成员仅看进度，文案「由管理员完成」）；
 * - 只读现有数据判定（不新增 API、不写业务状态、不模拟回执）；任一接口失败 → 该步「暂时无法检查」+ 重试；
 * - 第 5 步数据接口未就绪 → 「稍后开放」待定态（不算失败）。
 */
export function FirstRunChecklist() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const canReadAffiliate = useCan('affiliate:read');
  const canReadCampaigns = useCan('campaigns:read');
  const canManageCampaigns = useCan('campaigns:manage');
  const canSee = canReadAffiliate && canReadCampaigns && ws.length > 0;

  const accountsQuery = useQuery({
    queryKey: queryKeys.affiliate.networkAccounts(ws, { page: 0, size: 100, firstRun: true }),
    queryFn: () => listNetworkAccounts(ws, { page: 0, size: 100 }),
    enabled: canSee && canReadAffiliate,
    staleTime: 30_000,
  });
  const offersQuery = useQuery({
    queryKey: queryKeys.affiliate.offers(ws, { page: 0, size: 100, firstRun: true }),
    queryFn: () => listOffers(ws, { page: 0, size: 100 }),
    enabled: canSee && canReadAffiliate,
    staleTime: 30_000,
  });
  const campaignsQuery = useQuery({
    queryKey: queryKeys.campaigns.list(ws, { page: 0, size: 100, firstRun: true }),
    queryFn: () => listCampaigns(ws, { page: 0, size: 100 }),
    enabled: canSee && canReadCampaigns,
    staleTime: 30_000,
  });
  const tsaQuery = useQuery({
    queryKey: queryKeys.trafficSourceAccounts(ws),
    queryFn: () => listTrafficSourceAccounts(ws),
    enabled: canSee && canManageCampaigns,
    staleTime: 30_000,
  });

  const campaigns = campaignsQuery.data?.items ?? [];
  const campaignsToCheck = campaigns.filter((item) => item.status !== 'ARCHIVED').slice(0, 5);
  const launchQueries = useQueries({
    queries: campaignsToCheck.map((campaign) => ({
      queryKey: queryKeys.campaigns.launchTasks(ws, campaign.id),
      queryFn: () => listLaunchTasks(ws, campaign.id),
      enabled: canSee && canReadCampaigns,
      staleTime: 30_000,
    })),
  });
  const launchTasks = launchQueries.flatMap((query, index) =>
    (query.data ?? []).map((task) => ({
      campaignId: campaignsToCheck[index]?.id ?? '',
      status: task.status,
    })),
  );
  const launchFailed = launchQueries.some((query) => query.isError);

  if (!canSee) return null;

  const result = evaluateFirstRun({
    networkAccounts: accountsQuery.isError ? undefined : (accountsQuery.data?.items ?? undefined),
    offers: offersQuery.isError ? undefined : (offersQuery.data?.items ?? undefined),
    campaigns: campaignsQuery.isError ? undefined : campaigns,
    trafficSourceAccounts: canManageCampaigns
      ? tsaQuery.isError
        ? undefined
        : (tsaQuery.data ?? undefined)
      : undefined,
    launchTasks: campaignsQuery.isError || launchFailed ? undefined : launchTasks,
    failed: {
      account: accountsQuery.isError,
      offer: offersQuery.isError,
      campaign: campaignsQuery.isError,
      launch: canManageCampaigns && (tsaQuery.isError || launchFailed),
    },
    canManageLaunch: canManageCampaigns,
    conversionsReady: false,
    analyticsReady: false,
  });

  const anyError =
    result.steps.account === 'error' ||
    result.steps.offer === 'error' ||
    result.steps.campaign === 'error' ||
    result.steps.launch === 'error';
  const latestUpdated = Math.max(
    accountsQuery.dataUpdatedAt,
    offersQuery.dataUpdatedAt,
    campaignsQuery.dataUpdatedAt,
    tsaQuery.dataUpdatedAt,
  );

  const retry = () => {
    void accountsQuery.refetch();
    void offersQuery.refetch();
    void campaignsQuery.refetch();
    if (canManageCampaigns) void tsaQuery.refetch();
    launchQueries.forEach((query) => {
      void query.refetch();
    });
  };

  const ctaFor = (key: FirstRunStepKey) => {
    if (!canManageCampaigns) return null;
    if (key === 'account') {
      return (
        <Link
          to={`/w/${ws}/affiliate/accounts`}
          className="text-sm text-primary underline-offset-4 hover:underline"
        >
          {t('firstRun.cta.configure')}
        </Link>
      );
    }
    if (key === 'offer') {
      return (
        <Link
          to={`/w/${ws}/affiliate/offers`}
          className="text-sm text-primary underline-offset-4 hover:underline"
        >
          {t('firstRun.cta.offer')}
        </Link>
      );
    }
    if (key === 'campaign') {
      return (
        <Link
          to={`/w/${ws}/campaigns/new`}
          className="text-sm text-primary underline-offset-4 hover:underline"
        >
          {t('firstRun.cta.campaign')}
        </Link>
      );
    }
    if (key === 'launch') {
      const firstCampaign = campaignsToCheck[0];
      return (
        <span className="flex flex-wrap items-center gap-3">
          <Link
            to={`/w/${ws}/settings/integrations#traffic-source-accounts`}
            className="text-sm text-primary underline-offset-4 hover:underline"
          >
            {t('firstRun.cta.trafficSource')}
          </Link>
          {firstCampaign ? (
            <Link
              to={`/w/${ws}/campaigns/${firstCampaign.id}?tab=launch-tasks`}
              className="text-sm text-primary underline-offset-4 hover:underline"
            >
              {t('firstRun.cta.launch')}
            </Link>
          ) : null}
        </span>
      );
    }
    return null;
  };

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle>
            <h2 className="text-base font-semibold">{t('firstRun.title')}</h2>
          </CardTitle>
          <span className="text-sm text-muted-foreground">
            {t('firstRun.completed', { done: result.completed })}
          </span>
        </div>
        <div
          role="progressbar"
          aria-valuemin={0}
          aria-valuemax={5}
          aria-valuenow={result.completed}
          aria-label={t('firstRun.progressAria')}
          className="h-2 w-full overflow-hidden rounded bg-muted"
        >
          <div
            className="h-full bg-primary transition-all"
            style={{ width: `${(result.completed / 5) * 100}%` }}
          />
        </div>
        <p className="text-xs text-muted-foreground">
          {latestUpdated > 0
            ? t('firstRun.dataAsOf', {
                time: formatDateTime(new Date(latestUpdated).toISOString()),
              })
            : t('firstRun.autoCheck')}
          {t('firstRun.pollNote')}
        </p>
      </CardHeader>
      <CardContent className="space-y-3">
        {FIRST_RUN_STEPS.map((step, index) => {
          const state = result.steps[step.key];
          const isCurrent = result.currentStep === step.key;
          return (
            <div
              key={step.key}
              className={
                isCurrent
                  ? 'rounded-md border border-primary/60 bg-card p-3 shadow-sm'
                  : 'rounded-md border p-3'
              }
            >
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2 text-sm">
                    <span aria-hidden="true" className="font-mono text-xs text-muted-foreground">
                      {state === 'done' ? '✓' : `${index + 1}.`}
                    </span>
                    <span className="font-medium">{t(step.titleKey)}</span>
                    <span
                      className={
                        state === 'done'
                          ? 'text-xs text-success-foreground'
                          : state === 'error'
                            ? 'text-xs text-destructive'
                            : 'text-xs text-muted-foreground'
                      }
                    >
                      {t(STATE_KEYS[state])}
                      {isCurrent && state !== 'pending' && state !== 'error'
                        ? t('firstRun.current')
                        : ''}
                    </span>
                  </div>
                  <p className="text-xs text-muted-foreground">{t(step.descriptionKey)}</p>
                  {state === 'todo' && !canManageCampaigns && step.key !== 'data' ? (
                    <p className="text-xs text-muted-foreground">{t('firstRun.byAdmin')}</p>
                  ) : null}
                  {step.key === 'launch' && result.failedLaunchCampaignId ? (
                    <Link
                      to={`/w/${ws}/campaigns/${result.failedLaunchCampaignId}?tab=launch-tasks`}
                      className="text-xs text-destructive underline-offset-4 hover:underline"
                    >
                      {t('firstRun.launchFailed')}
                    </Link>
                  ) : null}
                </div>
                <div className="flex items-center gap-2">
                  {state === 'todo' || state === 'done' ? ctaFor(step.key) : null}
                </div>
              </div>
            </div>
          );
        })}
        <div className="flex flex-wrap items-center justify-between gap-2">
          {anyError ? (
            <Button size="sm" variant="outline" onClick={retry}>
              {t('firstRun.retryFailed')}
            </Button>
          ) : (
            <span className="text-xs text-muted-foreground">{t('firstRun.dataNote')}</span>
          )}
          <Button size="sm" variant="outline" onClick={retry}>
            {t('firstRun.recheck')}
          </Button>
        </div>
      </CardContent>
    </Card>
  );
}
