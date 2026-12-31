import { useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listWorkspaces } from '@/api/workspaces';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { StatusBadge } from '@/components/StatusBadge';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { queryKeys } from '@/lib/queryKeys';

/**
 * 工作区（`/settings/workspace`；workspace:read）：只读展示名称 / slug / 状态；
 * 更新名称、删除、转让工作区暂未开放（不渲染入口）；配置密钥只说明「由环境变量配置」，不显示值。
 */
export function WorkspacePage() {
  const { ws = '' } = useParams<{ ws: string }>();
  const query = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });

  if (query.isPending) return <PageSkeleton label="正在加载工作区…" />;
  if (query.isError) {
    return (
      <ErrorState
        message={isApiError(query.error) ? query.error.message : '加载工作区失败'}
        code={isApiError(query.error) ? query.error.code : undefined}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const workspace = query.data?.find((item) => item.id === ws) ?? null;
  if (!workspace) {
    return (
      <p className="text-sm text-muted-foreground">
        当前工作区信息未在列表中返回；可刷新重试或切换工作区后再看。
      </p>
    );
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">工作区信息</h2>
        </CardTitle>
        <CardDescription>
          只读展示：修改工作区名称 / 删除 / 转让工作区暂未开放（不提供入口）。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        <div className="grid gap-3 sm:grid-cols-3">
          <div>
            <div className="text-muted-foreground">名称</div>
            <div>{workspace.name}</div>
          </div>
          <div>
            <div className="text-muted-foreground">标识（slug）</div>
            <div>{workspace.slug}</div>
          </div>
          <div>
            <div className="text-muted-foreground">状态</div>
            <StatusBadge status={workspace.status} />
          </div>
        </div>
        <details className="rounded border bg-muted/30 p-2 text-xs">
          <summary className="cursor-pointer text-muted-foreground">技术信息</summary>
          <div className="mt-2 space-y-1">
            <p>工作区 ID：{workspace.id}</p>
            <p>配置密钥：由环境变量配置（不展示值）。</p>
          </div>
        </details>
      </CardContent>
    </Card>
  );
}
