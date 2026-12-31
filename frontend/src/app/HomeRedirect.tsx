import { Navigate } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { isApiError } from '@/api/problem';
import { listWorkspaces } from '@/api/workspaces';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { getLastWorkspace } from '@/features/workspace/last-workspace';
import { useI18n } from '@/i18n/I18nProvider';
import { queryKeys } from '@/lib/queryKeys';

/**
 * `/` 重定向（设计 §4.2）：已登录 → 最近工作区（sessionStorage）若仍可访问，否则只有 1 个工作区就自动进入，
 * 其余 → /choose-workspace。
 */
export function HomeRedirect() {
  const { t } = useI18n();
  const query = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });

  if (query.isPending) return <PageSkeleton label={t('common.loadingWorkspaces')} />;
  if (query.isError) {
    return (
      <ErrorState
        message={isApiError(query.error) ? query.error.message : t('common.loadWorkspacesFailed')}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const workspaces = query.data;
  if (!workspaces) return <PageSkeleton label={t('common.loadingWorkspaces')} />;
  const remembered = getLastWorkspace();
  if (remembered && workspaces.some((workspace) => workspace.id === remembered)) {
    return <Navigate to={`/w/${remembered}`} replace />;
  }
  if (workspaces.length === 1) {
    return <Navigate to={`/w/${workspaces[0].id}`} replace />;
  }
  return <Navigate to="/choose-workspace" replace />;
}
