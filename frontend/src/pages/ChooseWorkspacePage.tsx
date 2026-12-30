import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useNavigate } from 'react-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { isApiError } from '@/api/problem';
import { createWorkspace, listWorkspaces, type WorkspaceSummary } from '@/api/workspaces';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { LogoutButton } from '@/features/auth/LogoutButton';
import { useAuthMe } from '@/features/auth/useAuthMe';
import { createWorkspaceSchema, type CreateWorkspaceValues } from '@/features/auth/schemas';
import { rememberWorkspace } from '@/features/workspace/last-workspace';
import { env } from '@/lib/env';
import { queryKeys } from '@/lib/queryKeys';

/** 工作区选择（设计 §5.1 C）：GET /workspaces 列表 + POST /workspaces 创建（201 → 进入新 ws）。 */
export function ChooseWorkspacePage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const authMe = useAuthMe();
  const query = useQuery({ queryKey: queryKeys.workspaces(), queryFn: listWorkspaces });
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<CreateWorkspaceValues>({
    resolver: zodResolver(createWorkspaceSchema),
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
      setCreateError(isApiError(error) ? error.message : '创建工作区失败，请稍后重试');
    } finally {
      setCreating(false);
    }
  });

  return (
    <main className="mx-auto flex min-h-screen w-full max-w-2xl flex-col gap-6 p-6">
      <header className="flex items-center justify-between gap-4">
        <div>
          <p className="font-mono text-xs text-muted-foreground">{env.appName} · Web Console</p>
          <h1 className="text-xl font-semibold">选择工作区</h1>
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
            <h2 className="text-base font-semibold">我的工作区</h2>
          </CardTitle>
          <CardDescription>点击进入；可访问的工作区列表由后端按成员返回。</CardDescription>
        </CardHeader>
        <CardContent>
          {query.isPending ? <LoadingState label="正在加载工作区…" /> : null}
          {query.isError ? (
            <ErrorState
              message={isApiError(query.error) ? query.error.message : '加载工作区失败'}
              onRetry={() => {
                void query.refetch();
              }}
            />
          ) : null}
          {query.isSuccess && query.data.length === 0 ? (
            <p className="text-sm text-muted-foreground">还没有工作区，在下方创建第一个吧。</p>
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
            <h2 className="text-base font-semibold">创建工作区</h2>
          </CardTitle>
          <CardDescription>新工作区由你担任 OWNER。</CardDescription>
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
              <Label htmlFor="workspace-name">工作区名称</Label>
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
              创建工作区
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
