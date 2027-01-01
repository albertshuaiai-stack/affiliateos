import { Link, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listTrafficSources } from '@/api/campaigns';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import {
  Table,
  TableBody,
  TableCell,
  TableEmpty,
  TableHead,
  TableHeader,
  TableRow,
  TableWrapper,
} from '@/components/ui/table';
import { CampaignStatusBadge } from '@/features/campaigns/StatusBadge';
import { useI18n } from '@/i18n/useI18n';
import { queryKeys } from '@/lib/queryKeys';

/** 流量源目录（4.4）：8 条只读（code asc；仅 ACTIVE 可选）；需 campaigns:read。 */
export function TrafficSourcesPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const query = useQuery({
    queryKey: queryKeys.trafficSources(ws),
    queryFn: () => listTrafficSources(ws),
    enabled: ws.length > 0,
    staleTime: 5 * 60_000,
  });

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/settings`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        {t('settings.integrations.back')}
      </Link>
      <div>
        <h1 className="text-xl font-semibold">{t('settings.trafficSources.title')}</h1>
        <p className="text-sm text-muted-foreground">{t('settings.trafficSources.desc')}</p>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('settings.trafficSources.catalog')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          {query.isPending ? (
            <PageSkeleton label={t('settings.trafficSources.loading')} />
          ) : query.isError ? (
            <ErrorState
              message={
                isApiError(query.error)
                  ? query.error.message
                  : t('settings.trafficSources.loadFailed')
              }
              onRetry={() => {
                void query.refetch();
              }}
            />
          ) : (
            <TableWrapper>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>code</TableHead>
                    <TableHead>name</TableHead>
                    <TableHead>type</TableHead>
                    <TableHead>status</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {query.data && query.data.length > 0 ? (
                    query.data.map((source) => (
                      <TableRow key={source.id}>
                        <TableCell className="font-mono text-xs">{source.code}</TableCell>
                        <TableCell>{source.name}</TableCell>
                        <TableCell>{source.type}</TableCell>
                        <TableCell>
                          <CampaignStatusBadge status={source.status} />
                        </TableCell>
                      </TableRow>
                    ))
                  ) : (
                    <TableEmpty colSpan={4}>
                      <EmptyState
                        title={t('settings.trafficSources.emptyTitle')}
                        description={t('settings.trafficSources.emptyDesc')}
                      />
                    </TableEmpty>
                  )}
                </TableBody>
              </Table>
            </TableWrapper>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
