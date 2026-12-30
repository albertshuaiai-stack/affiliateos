import { Link, NavLink, Outlet, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { getOffer } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { MissingResource } from '@/components/feedback/MissingResource';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { queryKeys } from '@/lib/queryKeys';
import { cn } from '@/lib/utils';

/** Offer 详情外壳（4.3）：标题 + Tab（概览 / 佣金规则）；子页面用同一 offer query key（缓存命中）。 */
export function OfferLayout() {
  const { ws = '', offerId = '' } = useParams<{ ws: string; offerId: string }>();
  const query = useQuery({
    queryKey: queryKeys.affiliate.offer(ws, offerId),
    queryFn: () => getOffer(ws, offerId),
  });

  if (query.isPending) return <LoadingState label="正在加载 Offer…" />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title="Offer 不存在或已无权访问"
          description="该 Offer 可能不存在，或你没有访问权限。"
          backTo={`/w/${ws}/affiliate/offers`}
          backLabel="返回 Offers"
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载 Offer 失败'}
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
        ← 返回 Offers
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
      <nav aria-label="Offer 子导航" className="flex gap-1 border-b">
        <NavLink to={`/w/${ws}/affiliate/offers/${offer.id}`} end className={tabClass}>
          概览
        </NavLink>
        <NavLink to={`/w/${ws}/affiliate/offers/${offer.id}/commission-rules`} className={tabClass}>
          佣金规则
        </NavLink>
      </nav>
      <Outlet />
    </div>
  );
}
