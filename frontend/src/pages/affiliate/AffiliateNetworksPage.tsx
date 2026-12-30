import { useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listAffiliateNetworks } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { Button } from '@/components/ui/button';
import { Select } from '@/components/ui/select';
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
import { NETWORK_STATUSES } from '@/features/affiliate/options';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { queryKeys } from '@/lib/queryKeys';
import { statusLabel } from '@/lib/statusLabels';
import { useUrlQuery } from '@/lib/url-state';

/** 平台目录（4.3 只读）：GET /affiliate-networks（数组，status 过滤；无凭证/密钥内容）。 */
export function AffiliateNetworksPage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const status = params.get('status') ?? '';
  const query = useQuery({
    queryKey: queryKeys.affiliate.networks(ws, status),
    queryFn: () => listAffiliateNetworks(ws, status ? { status } : {}),
  });

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold">平台目录</h1>
          <p className="text-sm text-muted-foreground">
            联盟平台目录（只读；不包含任何凭证/密钥内容）。
          </p>
        </div>
        <label className="flex items-center gap-2 text-sm">
          <span>按状态筛选</span>
          <Select
            aria-label="按状态筛选"
            className="h-8 w-32"
            value={status}
            onChange={(event) => setQuery({ status: event.target.value || null })}
          >
            <option value="">全部</option>
            {NETWORK_STATUSES.map((option) => (
              <option key={option} value={option}>
                {statusLabel(option)}
              </option>
            ))}
          </Select>
        </label>
      </div>

      {query.isPending ? <LoadingState label="正在加载平台目录…" /> : null}
      {query.isError ? (
        <ErrorState
          message={isApiError(query.error) ? query.error.message : '加载平台目录失败'}
          onRetry={() => {
            void query.refetch();
          }}
        />
      ) : null}

      {query.isSuccess ? (
        <TableWrapper>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>代码</TableHead>
                <TableHead>名称</TableHead>
                <TableHead>官网</TableHead>
                <TableHead>默认币种</TableHead>
                <TableHead>状态</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {query.data.length === 0 ? (
                <TableEmpty colSpan={5}>
                  <div className="space-y-2">
                    <p>{status ? '没有符合条件的结果。' : '暂无平台目录。'}</p>
                    {status ? (
                      <Button variant="link" size="sm" onClick={() => setQuery({ status: null })}>
                        清除筛选
                      </Button>
                    ) : null}
                  </div>
                </TableEmpty>
              ) : (
                query.data.map((network) => (
                  <TableRow key={network.id}>
                    <TableCell className="font-mono text-xs">{network.code}</TableCell>
                    <TableCell className="font-medium">{network.name}</TableCell>
                    <TableCell className="max-w-[280px] truncate">
                      {network.websiteUrl ? (
                        <a
                          href={network.websiteUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="text-primary underline-offset-4 hover:underline"
                          title={network.websiteUrl}
                        >
                          {network.websiteUrl}
                        </a>
                      ) : (
                        '—'
                      )}
                    </TableCell>
                    <TableCell>{network.defaultCurrency ?? '—'}</TableCell>
                    <TableCell>
                      <StatusBadge status={network.status} />
                    </TableCell>
                  </TableRow>
                ))
              )}
            </TableBody>
          </Table>
        </TableWrapper>
      ) : null}
    </div>
  );
}
