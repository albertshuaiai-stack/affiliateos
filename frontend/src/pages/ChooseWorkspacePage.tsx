import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { useNavigate } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { isApiError } from '@/api/problem';
import { createWorkspace, listWorkspaces, type WorkspaceSummary } from '@/api/workspaces';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { LogoutButton } from '@/features/auth/LogoutButton';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { createWorkspaceSchema, type CreateWorkspaceValues } from '@/features/auth/schemas';
import { rememberWorkspace } from '@/features/workspace/last-workspace';
import { useI18n } from '@/i18n/useI18n';
import { useDocumentTitle } from '@/i18n/useDocumentTitle';
import { env } from '@/lib/env';
import { queryKeys } from '@/lib/queryKeys';

/** 工作区选择（设计 §5.1 C）：GET /workspaces 列表 + POST /workspaces 创建（201 → 进入新 ws）。 */
export function ChooseWorkspacePage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const authMe = useAuthMe();
  const { t } = useI18n();
  useDocumentTitle('auth.choose.title');
  const query = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<CreateWorkspaceValues>({
    resolver: localizedZodResolver(createWorkspaceSchema),
    defaultValues: { name: '' },
  });

  const onCreate = handleSubmit(async (values) => {
    setCreating(true);
    setCreateError(null);
    try {
      const workspace = await createWorkspace(values.name);
      queryClient.setQueryData<WorkspaceSummary[]>(queryKeys.workspaces(), (previous = []) => [
        ...previous,
        workspace,
      ]);
      reset();
      navigate(`/w/${workspace.id}`);
    } catch (error) {
      setCreateError(isApiError(error) ? error.message : t('auth.choose.createFailed'));
    } finally {
      setCreating(false);
    }
  });

  return (
    <main className="mx-auto flex min-h-screen w-full max-w-2xl flex-col gap-6 p-6">
      <header className="flex items-center justify-between gap-4">
        <div>
          <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
          <h1 className="text-xl font-semibold">{t('auth.choose.title')}</h1>
        </div>
        <div className="flex items-center gap-3 text-sm">
          {authMe.data ? (
            <span className="text-muted-foreground" title={authMe.data.userId}>
              {authMe.data.email}
            </span>
          ) : null}
          <LogoutButton />
        </div>
      </header>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('auth.choose.myWorkspaces')}</h2>
          </CardTitle>
          <CardDescription>{t('auth.choose.desc')}</CardDescription>
        </CardHeader>
        <CardContent>
          {query.isPending ? <PageSkeleton label={t('common.loadingWorkspaces')} /> : null}
          {query.isError ? (
            <ErrorState
              message={
                isApiError(query.error) ? query.error.message : t('common.loadWorkspacesFailed')
              }
              onRetry={() => {
                void query.refetch();
              }}
            />
          ) : null}
          {query.isSuccess && query.data.length === 0 ? (
            <p className="text-sm text-muted-foreground">{t('auth.choose.empty')}</p>
          ) : null}
          {query.isSuccess && query.data.length > 0 ? (
            <ul className="space-y-2">
              {query.data.map((workspace) => (
                <li key={workspace.id}>
                  <button
                    type="button"
                    className="flex w-full items-center justify-between rounded-md border px-4 py-3 text-left text-sm transition-colors hover:bg-accent"
                    onClick={() => {
                      rememberWorkspace(workspace.id);
                      navigate(`/w/${workspace.id}`);
                    }}
                  >
                    <span className="font-medium">{workspace.name}</span>
                    <span className="font-mono text-xs text-muted-foreground">
                      {workspace.slug}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          ) : null}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('auth.choose.createTitle')}</h2>
          </CardTitle>
          <CardDescription>{t('auth.choose.createDesc')}</CardDescription>
        </CardHeader>
        <CardContent>
          <form
            onSubmit={(event) => {
              void onCreate(event);
            }}
            className="flex items-end gap-3"
            noValidate
          >
            <div className="flex-1 space-y-1.5">
              <Label htmlFor="workspace-name">{t('auth.choose.name')}</Label>
              <Input
                id="workspace-name"
                maxLength={120}
                autoComplete="organization"
                aria-invalid={errors.name ? true : undefined}
                aria-describedby={errors.name ? 'workspace-name-error' : undefined}
                {...register('name')}
              />
              {errors.name ? (
                <p id="workspace-name-error" role="alert" className="text-xs text-destructive">
                  {errors.name.message}
                </p>
              ) : null}
            </div>
            <Button type="submit" loading={creating}>
              {t('auth.choose.submit')}
            </Button>
          </form>
          {createError ? (
            <p role="alert" className="mt-3 text-sm text-destructive">
              {createError}
            </p>
          ) : null}
        </CardContent>
      </Card>
    </main>
  );
}
