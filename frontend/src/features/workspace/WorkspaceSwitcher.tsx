import type { ChangeEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { listWorkspaces } from '@/api/workspaces';
import { useI18n } from '@/i18n/useI18n';
import { queryKeys } from '@/lib/queryKeys';

/**
 * 工作区切换器（设计 §4.1 / P1-1）：
 * - 切换即改 URL（保留当前模块路径若存在）；
 * - 切换前 cancel + remove 旧 ws 的全部缓存（['ws', prev]），绝不跨 ws 复用；
 * - 新 ws 的 G1 权限上下文随路由变化重新拉取。
 */
export function WorkspaceSwitcher({ currentWorkspaceId }: { currentWorkspaceId: string }) {
  const { t } = useI18n();
  const navigate = useNavigate();
  const location = useLocation();
  const queryClient = useQueryClient();
  const query = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });
  const workspaces = query.data ?? [];
  const current = workspaces.find((workspace) => workspace.id === currentWorkspaceId);

  function handleChange(event: ChangeEvent<HTMLSelectElement>): void {
    const nextId = event.target.value;
    if (nextId === currentWorkspaceId) return;
    void queryClient.cancelQueries({ queryKey: queryKeys.workspace(currentWorkspaceId) });
    queryClient.removeQueries({ queryKey: queryKeys.workspace(currentWorkspaceId) });
    const suffix = location.pathname.replace(/^\/w\/[^/]+/, '');
    navigate(`/w/${nextId}${suffix}${location.search}`);
  }

  return (
    <div className="flex items-center gap-2 text-sm">
      <select
        aria-label={t('settings.switcher.aria')}
        className="h-8 rounded-md border border-input bg-background px-2 text-sm"
        value={currentWorkspaceId}
        onChange={handleChange}
      >
        {current ? null : <option value={currentWorkspaceId}>{currentWorkspaceId}</option>}
        {workspaces.map((workspace) => (
          <option key={workspace.id} value={workspace.id}>
            {workspace.name}
          </option>
        ))}
      </select>
      {query.isError ? (
        <span className="text-xs text-destructive" role="status">
          {t('settings.switcher.loadFailed')}
        </span>
      ) : null}
      <Link
        to="/choose-workspace"
        className="text-xs text-primary underline-offset-4 hover:underline"
      >
        {t('settings.switcher.all')}
      </Link>
    </div>
  );
}
