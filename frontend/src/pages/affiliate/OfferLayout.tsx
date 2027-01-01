import { Link, NavLink, Outlet, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { getOffer } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { queryKeys } from '@/lib/queryKeys';
import { useI18n } from '@/i18n/useI18n';
import { cn } from '@/lib/utils';

/** Offer 详情外壳（4.3）：标题 + Tab（概览 / 佣金规则）；子页面用同一 offer query key（缓存命中）。 */
export function OfferLayout() {
  const { t } = useI18n();
  const { ws = '', offerId = '' } = useParams<{ ws: string; offerId: string }>();
  const query = useQuery({
    queryKey: queryKeys.affiliate.offer(ws, offerId),
    queryFn: () => getOffer(ws, offerId),
  });

  if (query.isPending) return <PageSkeleton label={t('affiliate.offer.loading')} />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title={t('affiliate.offer.notFoundTitle')}
          description={t('affiliate.offer.notFoundDesc')}
          backTo={`/w/${ws}/affiliate/offers`}
          backLabel={t('affiliate.offer.backOffers')}
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : t('affiliate.offer.loadFailed')}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const offer = query.data;
  const tabClass = ({ isActive }: { isActive: boolean }) =>
    cn(
      '-mb-px border-b-2 px-3 py-2 text-sm transition-colors',
      isActive
        ? 'border-primary font-medium text-primary'
        : 'border-transparent text-muted-foreground hover:text-foreground',
    );

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/affiliate/offers`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('affiliate.offer.backArrow')}
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">{offer.name}</h1>
        <StatusBadge status={offer.status} />
        <span className="font-mono text-xs text-muted-foreground">
          {offer.externalOfferId ?? offer.id}
        </span>
        {offer.currency ? (
          <span className="text-xs text-muted-foreground">{offer.currency}</span>
        ) : null}
      </div>
      <nav aria-label={t('affiliate.offer.navAria')} className="flex gap-1 border-b">
        <NavLink to={`/w/${ws}/affiliate/offers/${offer.id}`} end className={tabClass}>
          {t('affiliate.offer.tab.overview')}
        </NavLink>
        <NavLink to={`/w/${ws}/affiliate/offers/${offer.id}/commission-rules`} className={tabClass}>
          {t('affiliate.offer.tab.rules')}
        </NavLink>
      </nav>
      <Outlet />
    </div>
  );
}
