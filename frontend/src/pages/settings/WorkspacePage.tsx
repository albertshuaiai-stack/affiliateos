import { useParams } from 'react-router';
import { useQuery } from '@tanstack/react-query';
import { listWorkspaces } from '@/api/workspaces';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { StatusBadge } from '@/components/StatusBadge';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { useI18n } from '@/i18n/useI18n';
import { queryKeys } from '@/lib/queryKeys';

/**
 * 工作区（`/settings/workspace`；workspace:read）：只读展示名称 / slug / 状态；
 * 更新名称、删除、转让工作区暂未开放（不渲染入口）；配置密钥只说明「由环境变量配置」，不显示值。
 */
export function WorkspacePage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const query = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });

  if (query.isPending) return <PageSkeleton label={t('common.loadingWorkspaces')} />;
  if (query.isError) {
    return (
      <ErrorState
        message={isApiError(query.error) ? query.error.message : t('common.loadWorkspacesFailed')}
        code={isApiError(query.error) ? query.error.code : undefined}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const workspace = query.data?.find((item) => item.id === ws) ?? null;
  if (!workspace) {
    return <p className="text-sm text-muted-foreground">{t('settings.workspace.notFound')}</p>;
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('settings.workspace.title')}</h2>
        </CardTitle>
        <CardDescription>{t('settings.workspace.desc')}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        <div className="grid gap-3 sm:grid-cols-3">
          <div>
            <div className="text-muted-foreground">{t('settings.workspace.name')}</div>
            <div>{workspace.name}</div>
          </div>
          <div>
            <div className="text-muted-foreground">{t('settings.workspace.slug')}</div>
            <div>{workspace.slug}</div>
          </div>
          <div>
            <div className="text-muted-foreground">{t('settings.workspace.status')}</div>
            <StatusBadge status={workspace.status} />
          </div>
        </div>
        <details className="rounded border bg-muted/30 p-2 text-xs">
          <summary className="cursor-pointer text-muted-foreground">
            {t('settings.workspace.tech')}
          </summary>
          <div className="mt-2 space-y-1">
            <p>{t('settings.workspace.id', { id: workspace.id })}</p>
            <p>{t('settings.workspace.secret')}</p>
          </div>
        </details>
      </CardContent>
    </Card>
  );
}
