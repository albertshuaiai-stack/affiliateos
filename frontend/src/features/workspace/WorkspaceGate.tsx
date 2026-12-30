import { useEffect } from 'react';
import { Outlet, useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { isApiError } from '@/api/problem';
import { getWorkspaceMe } from '@/api/workspaces';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { ForbiddenPage } from '@/pages/ForbiddenPage';
import { queryKeys } from '@/lib/queryKeys';
import { rememberWorkspace } from './last-workspace';
import { WorkspaceMeContext } from './workspace-context';

/**
 * 工作区路由门（G1）：加载 `GET /workspaces/{ws}/me` 权限上下文 → 提供 useCan/usePermissions；
 * - 加载中：骨架/加载态，暂不渲染模块（设计 §4.1）；
 * - 403/404：403 页面（统一不泄露存在性）；
 * - 其它错误：错误态 + 手动重试；
 * - 备注：该查询 key 为 ['ws', workspaceId, 'me']（P1-1），切换 ws 时旧缓存由切换器清除。
 */
export function WorkspaceGate() {
  const { ws = '' } = useParams<{ ws: string }>();
  const meQuery = useQuery({
    queryKey: queryKeys.me(ws),
    queryFn: () => getWorkspaceMe(ws),
    enabled: ws.length > 0,
    staleTime: 60_000,
  });

  useEffect(() => {
    if (meQuery.isSuccess) rememberWorkspace(ws);
  }, [meQuery.isSuccess, ws]);

  if (!ws) return <ForbiddenPage embedded />;
  if (meQuery.isPending) return <LoadingState label="正在加载工作区权限…" />;
  if (meQuery.isError) {
    const error = meQuery.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return <ForbiddenPage embedded />;
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载工作区权限失败'}
        onRetry={() => {
          void meQuery.refetch();
        }}
      />
    );
  }

  const me = meQuery.data;
  if (!me) return <LoadingState label="正在加载工作区权限…" />;

  return (
    <WorkspaceMeContext.Provider value={me}>
      <Outlet />
    </WorkspaceMeContext.Provider>
  );
}
