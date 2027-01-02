import { createContext, useContext, useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { getCurrentLocale, tFor } from '@/i18n';
import { Link, useLocation, useParams, useSearchParams } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  campaignAction,
  getCampaign,
  type Campaign,
  type CampaignAction,
  type CampaignMapping,
  type OfferSummary,
} from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
import { Button } from '@/components/ui/button';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import {
  campaignActionMeta,
  availableCampaignActions,
  campaignEditable,
  formatBudget,
  formatTarget,
} from '@/features/campaigns/options';
import { CampaignStatusBadge } from '@/features/campaigns/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { cn } from '@/lib/utils';
import { CampaignAdGroupsPage } from './CampaignAdGroupsPage';
import { CampaignLaunchTasksPage } from './CampaignLaunchTasksPage';
import { CampaignMappingsPage } from './CampaignMappingsPage';
import { CampaignOverviewPage } from './CampaignOverviewPage';
import { CampaignPlacementsPage } from './CampaignPlacementsPage';
import { CampaignTrackingLinksPage } from './CampaignTrackingLinksPage';

export interface CampaignLayoutContext {
  ws: string;
  campaign: Campaign;
  offer: OfferSummary | null;
  mappings: CampaignMapping[];
}

const CampaignContext = createContext<CampaignLayoutContext | null>(null);

/** Tab 子页面读取布局上下文（campaign/offer/mappings 来自同一个 detail query 缓存）。 */
export function useCampaignLayout(): CampaignLayoutContext {
  const value = useContext(CampaignContext);
  if (!value) throw new Error(tFor(getCurrentLocale(), 'campaign.layout.hookError'));
  return value;
}

const TABS = [
  { key: 'overview', labelKey: 'campaign.tab.overview' },
  { key: 'ad-groups', labelKey: 'campaign.tab.adGroups' },
  { key: 'launch-tasks', labelKey: 'campaign.tab.launchTasks' },
  { key: 'tracking-links', labelKey: 'campaign.tab.trackingLinks' },
  { key: 'placements', labelKey: 'campaign.tab.placements' },
  { key: 'mappings', labelKey: 'campaign.tab.mappings' },
] as const;

type TabKey = (typeof TABS)[number]['key'];

function readTab(value: string | null): TabKey {
  const found = TABS.find((tab) => tab.key === value);
  return found ? found.key : 'overview';
}

/**
 * Campaign 详情外壳（设计 §4.2/§5.1 G）：头部信息 + 状态动作（确认对话框）+ 嵌套 Tab。
 * Tab 入 URL：`/w/:ws/campaigns/:campaignId?tab=ad-groups|launch-tasks|tracking-links|placements|mappings`
 *（无 tab = 概览）；路径型旧链接由路由层重定向兼容。
 * 不提供草稿→启用 的直接激活按钮（只能由 Launch Task 结果触发）。
 */
export function CampaignLayout() {
  const { t, locale } = useI18n();
  const { ws = '', campaignId = '' } = useParams<{ ws: string; campaignId: string }>();
  const [searchParams] = useSearchParams();
  const tab = readTab(searchParams.get('tab'));
  const canManage = useCan('campaigns:manage');
  const queryClient = useQueryClient();
  const toast = useToast();
  const location = useLocation();
  const created = (location.state as { created?: boolean } | null)?.created === true;
  const [actionTarget, setActionTarget] = useState<CampaignAction | null>(null);
  const [actionPending, setActionPending] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  const query = useQuery({
    queryKey: queryKeys.campaigns.detail(ws, campaignId),
    queryFn: () => getCampaign(ws, campaignId),
    enabled: ws.length > 0 && campaignId.length > 0,
  });

  if (query.isPending) return <PageSkeleton label={t('campaign.common.loading')} />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title={t('campaign.layout.notFoundTitle')}
          description={t('campaign.layout.notFoundDesc')}
          backTo={`/w/${ws}/campaigns`}
          backLabel={t('campaign.layout.back')}
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : t('campaign.common.loadFailed')}
        code={isApiError(error) ? error.code : undefined}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const { campaign, offer, mappings } = query.data;
  const actions = canManage ? availableCampaignActions(campaign.status) : [];
  const editable = campaignEditable(campaign.status);

  const confirmAction = async () => {
    const action = actionTarget;
    if (!action) return;
    setActionPending(true);
    setActionError(null);
    try {
      await campaignAction(ws, campaign.id, action);
      await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
      toast.success(t('campaign.layout.actionDone', { action: campaignActionMeta(action).label }));
      setActionTarget(null);
    } catch (error) {
      if (isApiError(error) && error.status === 409) {
        // 状态已变更：刷新详情 + 提示
        await queryClient.invalidateQueries({ queryKey: queryKeys.campaigns.all(ws) });
        setActionError(t('campaign.common.refreshedError', { message: error.message }));
      } else {
        setActionError(isApiError(error) ? error.message : t('campaign.common.actionFailed'));
      }
    } finally {
      setActionPending(false);
    }
  };

  const meta = actionTarget ? campaignActionMeta(actionTarget) : null;
  const tabHref = (key: TabKey) =>
    key === 'overview'
      ? `/w/${ws}/campaigns/${campaign.id}`
      : `/w/${ws}/campaigns/${campaign.id}?tab=${key}`;

  return (
    <CampaignContext.Provider value={{ ws, campaign, offer, mappings }}>
      <div className="space-y-4">
        <Link
          to={`/w/${ws}/campaigns`}
          className="inline-block text-sm text-primary underline-offset-4 hover:underline"
        >
          {t('campaign.layout.backArrow')}
        </Link>

        {created ? (
          <p
            role="status"
            className="rounded-md border border-success/30 bg-success/10 px-3 py-2 text-sm"
          >
            {t('campaign.layout.draftNote')}
          </p>
        ) : null}

        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1">
            <div className="flex flex-wrap items-center gap-3">
              <h1 className="text-xl font-semibold">{campaign.name}</h1>
              <CampaignStatusBadge status={campaign.status} />
              <span className="font-mono text-xs text-muted-foreground">{campaign.code}</span>
            </div>
            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-muted-foreground">
              <span>
                {t('campaign.common.offerPrefix')}
                <Link
                  to={`/w/${ws}/affiliate/offers/${campaign.offerId}`}
                  className="text-primary underline-offset-4 hover:underline"
                >
                  {campaign.offerName || campaign.offerId}
                </Link>
              </span>
              <span>
                {t('campaign.common.trafficSourcePrefix')}
                {campaign.trafficSourceCode}
              </span>
              <span>
                {t('campaign.common.countryPrefix')}
                {campaign.country}
              </span>
              <span>
                {t('campaign.common.budgetPrefix')}
                {formatBudget(campaign.dailyBudget, campaign.budgetCurrency)}
              </span>
              <span>
                {t('campaign.common.targetPrefix')}
                {formatTarget(campaign.targetType, campaign.targetValue)}
              </span>
              <span>
                {t('campaign.common.createdPrefix')}
                {formatDateTime(campaign.createdAt)}
              </span>
              <span>
                {t('campaign.common.updatedPrefix')}
                {formatDateTime(campaign.updatedAt)}
              </span>
            </div>
            {campaign.tags.length > 0 ? (
              <div className="flex flex-wrap gap-1">
                {campaign.tags.map((tag) => (
                  <span
                    key={tag}
                    className="rounded bg-muted px-1.5 py-0.5 text-xs text-foreground"
                  >
                    #{tag}
                  </span>
                ))}
              </div>
            ) : null}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {canManage ? (
              actions.length > 0 ? (
                actions.map((action) => (
                  <Button
                    key={action}
                    variant="outline"
                    size="sm"
                    onClick={() => {
                      setActionError(null);
                      setActionTarget(action);
                    }}
                  >
                    {campaignActionMeta(action).label}
                  </Button>
                ))
              ) : (
                <span className="text-xs text-muted-foreground">
                  {t('campaign.layout.noActions')}
                </span>
              )
            ) : (
              <span className="text-xs text-muted-foreground">{t('campaign.common.readOnly')}</span>
            )}
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
          {campaign.status === 'DRAFT' ? <span>{t('campaign.layout.draftHint')}</span> : null}
          {!editable ? (
            <span>
              {t('campaign.layout.notEditable', {
                status: statusLabel(campaign.status, locale),
                action: actions.includes('archive')
                  ? t('campaign.common.archive')
                  : t('campaign.common.view'),
              })}
            </span>
          ) : null}
        </div>

        <nav aria-label={t('campaign.layout.navAria')} className="flex flex-wrap gap-1 border-b">
          {TABS.map((item) => (
            <Link
              key={item.key}
              to={tabHref(item.key)}
              replace
              aria-current={tab === item.key ? 'page' : undefined}
              className={cn(
                '-mb-px border-b-2 px-3 py-2 text-sm transition-colors',
                tab === item.key
                  ? 'border-primary font-medium text-primary'
                  : 'border-transparent text-muted-foreground hover:text-foreground',
              )}
            >
              {t(item.labelKey)}
            </Link>
          ))}
        </nav>

        {tab === 'overview' ? <CampaignOverviewPage /> : null}
        {tab === 'ad-groups' ? <CampaignAdGroupsPage /> : null}
        {tab === 'launch-tasks' ? <CampaignLaunchTasksPage /> : null}
        {tab === 'tracking-links' ? <CampaignTrackingLinksPage /> : null}
        {tab === 'placements' ? <CampaignPlacementsPage /> : null}
        {tab === 'mappings' ? <CampaignMappingsPage /> : null}

        <ConfirmDialog
          open={actionTarget !== null && meta !== null}
          title={meta?.title ?? ''}
          description={meta?.description}
          confirmLabel={meta?.label}
          danger={meta?.danger}
          acknowledge={meta?.acknowledge ?? false}
          pending={actionPending}
          error={actionError}
          onCancel={() => {
            if (actionPending) return;
            setActionTarget(null);
            setActionError(null);
          }}
          onConfirm={() => {
            void confirmAction();
          }}
        />
      </div>
    </CampaignContext.Provider>
  );
}
