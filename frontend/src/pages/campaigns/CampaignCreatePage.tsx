import { Link, useNavigate, useParams } from 'react-router';
import { useI18n } from '@/i18n/useI18n';
import { useQuery } from '@tanstack/react-query';
import { listOffers } from '@/api/affiliate';
import { listTrafficSources } from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { queryKeys } from '@/lib/queryKeys';
import { CampaignCreateForm } from './CampaignCreateForm';

/** 新建 Campaign 独立页（`/w/:ws/campaigns/new`；设计 §4.2）。权限：campaigns:manage（路由门控）。 */
export function CampaignCreatePage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const navigate = useNavigate();
  const offersQuery = useQuery({
    queryKey: queryKeys.affiliate.offers(ws, { page: 0, size: 100, picker: true }),
    queryFn: () => listOffers(ws, { page: 0, size: 100 }),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });
  const sourcesQuery = useQuery({
    queryKey: queryKeys.trafficSources(ws),
    queryFn: () => listTrafficSources(ws),
    enabled: ws.length > 0,
    staleTime: 5 * 60_000,
  });

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/campaigns`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('campaign.layout.backArrow')}
      </Link>
      <h1 className="text-xl font-semibold">{t('campaign.common.newCampaign')}</h1>
      {offersQuery.isPending ? (
        <PageSkeleton label={t('campaign.createPage.loadingOffers')} />
      ) : offersQuery.isError ? (
        <ErrorState
          message={
            isApiError(offersQuery.error)
              ? offersQuery.error.message
              : t('campaign.createPage.loadOffersFailed')
          }
          code={isApiError(offersQuery.error) ? offersQuery.error.code : undefined}
          onRetry={() => {
            void offersQuery.refetch();
          }}
        />
      ) : (
        <CampaignCreateForm
          workspaceId={ws}
          offers={offersQuery.data?.items ?? []}
          sources={sourcesQuery.data ?? []}
          onCancel={() => navigate(`/w/${ws}/campaigns`)}
        />
      )}
    </div>
  );
}
