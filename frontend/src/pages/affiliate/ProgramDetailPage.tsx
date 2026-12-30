import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getProgram, updateProgram, type Program } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
import { MissingResource } from '@/components/feedback/MissingResource';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardGrid, CardHeader, CardTitle } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Select } from '@/components/ui/select';
import { PROGRAM_STATUS_TRANSITIONS, statusOptions } from '@/features/affiliate/options';
import { programUpdateSchema, type ProgramUpdateValues } from '@/features/affiliate/schemas';
import { StatusBadge } from '@/features/affiliate/StatusBadge';
import { useCan } from '@/features/workspace/workspace-context';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';

function ProgramEditCard({ workspaceId, program }: { workspaceId: string; program: Program }) {
  const queryClient = useQueryClient();
  const [submitting, setSubmitting] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [archiving, setArchiving] = useState(false);
  const [archiveError, setArchiveError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<ProgramUpdateValues>({
    resolver: zodResolver(programUpdateSchema),
    defaultValues: {
      name: program.name,
      advertiserName: program.advertiserName ?? '',
      programUrl: program.programUrl ?? '',
      status: program.status as ProgramUpdateValues['status'],
    },
  });
  const options = statusOptions(PROGRAM_STATUS_TRANSITIONS, program.status);
  const archived = program.status === 'ARCHIVED';

  const onSubmit = handleSubmit(async (values) => {
    setSubmitting(true);
    setNotice(null);
    setSubmitError(null);
    try {
      const saved = await updateProgram(workspaceId, program.id, {
        name: values.name,
        advertiserName: values.advertiserName.trim(),
        programUrl: values.programUrl.trim(),
        status: values.status,
      });
      reset({
        name: saved.name,
        advertiserName: saved.advertiserName ?? '',
        programUrl: saved.programUrl ?? '',
        status: saved.status as ProgramUpdateValues['status'],
      });
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      setNotice('已保存。');
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : '保存失败，请稍后重试');
    } finally {
      setSubmitting(false);
    }
  });

  async function handleArchive(): Promise<void> {
    setArchiving(true);
    setArchiveError(null);
    try {
      const saved = await updateProgram(workspaceId, program.id, { status: 'ARCHIVED' });
      reset({
        name: saved.name,
        advertiserName: saved.advertiserName ?? '',
        programUrl: saved.programUrl ?? '',
        status: saved.status as ProgramUpdateValues['status'],
      });
      await queryClient.invalidateQueries({ queryKey: queryKeys.affiliate.all(workspaceId) });
      setConfirmOpen(false);
      setNotice('已归档。');
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : '归档失败，请稍后重试');
    } finally {
      setArchiving(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">编辑 Program</h2>
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-3">
        <form
          onSubmit={(event) => {
            void onSubmit(event);
          }}
          className="grid gap-4 sm:grid-cols-2"
          noValidate
        >
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-name">Program 名称</Label>
            <Input
              id="program-edit-name"
              maxLength={200}
              aria-invalid={errors.name ? true : undefined}
              {...register('name')}
            />
            {errors.name ? (
              <p role="alert" className="text-xs text-destructive">
                {errors.name.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-status">状态</Label>
            <Select id="program-edit-status" {...register('status')}>
              {options.map((option) => (
                <option key={option} value={option}>
                  {option}
                </option>
              ))}
            </Select>
            <p className="text-xs text-muted-foreground">
              状态机：ACTIVE→PAUSED/ENDED/ARCHIVED；ARCHIVED 为终态，不能回退。
            </p>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-advertiser">广告主名称</Label>
            <Input id="program-edit-advertiser" maxLength={200} {...register('advertiserName')} />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-url">Program URL</Label>
            <Input
              id="program-edit-url"
              maxLength={2048}
              placeholder="https://"
              aria-invalid={errors.programUrl ? true : undefined}
              {...register('programUrl')}
            />
            {errors.programUrl ? (
              <p role="alert" className="text-xs text-destructive">
                {errors.programUrl.message}
              </p>
            ) : null}
          </div>
          {submitError ? (
            <p
              role="alert"
              className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive sm:col-span-2"
            >
              {submitError}
            </p>
          ) : null}
          {notice ? (
            <p role="status" className="text-sm text-muted-foreground sm:col-span-2">
              {notice}
            </p>
          ) : null}
          <div className="flex flex-wrap items-center gap-2 sm:col-span-2">
            <Button type="submit" loading={submitting}>
              保存
            </Button>
            {!archived ? (
              <Button
                type="button"
                variant="destructive"
                onClick={() => {
                  setArchiveError(null);
                  setConfirmOpen(true);
                }}
              >
                归档 Program
              </Button>
            ) : (
              <span className="text-xs text-muted-foreground">已归档（终态，不可回退）。</span>
            )}
          </div>
        </form>
      </CardContent>
      <ConfirmDialog
        open={confirmOpen}
        title="归档 Program？"
        description="归档后 Program 进入终态（不可恢复）；已归档的 Program 不能用于新建 Offer，关联 Offer 的原有数据仍保留。"
        confirmLabel="归档"
        pending={archiving}
        error={archiveError}
        onConfirm={() => {
          void handleArchive();
        }}
        onCancel={() => {
          if (!archiving) {
            setConfirmOpen(false);
            setArchiveError(null);
          }
        }}
      />
    </Card>
  );
}

/** Program 详情（4.3）：基本信息 + 编辑/归档（affiliate:manage）。 */
export function ProgramDetailPage() {
  const { ws = '', programId = '' } = useParams<{ ws: string; programId: string }>();
  const canManage = useCan('affiliate:manage');
  const query = useQuery({
    queryKey: queryKeys.affiliate.program(ws, programId),
    queryFn: () => getProgram(ws, programId),
  });

  if (query.isPending) return <LoadingState label="正在加载 Program…" />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title="Program 不存在或已无权访问"
          description="该 Program 可能不存在，或你没有访问权限。"
          backTo={`/w/${ws}/affiliate/programs`}
          backLabel="返回 Programs"
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : '加载 Program 失败'}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }

  const program = query.data;

  return (
    <div className="space-y-4">
      <Link
        to={`/w/${ws}/affiliate/programs`}
        className="inline-block text-sm text-primary underline-offset-4 hover:underline"
      >
        ← 返回 Programs
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">{program.name}</h1>
        <StatusBadge status={program.status} />
        <span className="font-mono text-xs text-muted-foreground">{program.networkCode}</span>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">基本信息</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">外部 Program ID</dt>
              <dd className="font-mono text-xs">{textOrDash(program.externalProgramId)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">广告主</dt>
              <dd>{textOrDash(program.advertiserName)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Program URL</dt>
              <dd className="break-all">{textOrDash(program.programUrl)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">平台代码</dt>
              <dd className="font-mono text-xs">{program.networkCode}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">来源</dt>
              <dd>{textOrDash(program.source)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">平台账号 ID</dt>
              <dd className="font-mono text-xs">{program.networkAccountId}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">创建时间</dt>
              <dd className="text-xs">{formatDateTime(program.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">更新时间</dt>
              <dd className="text-xs">{formatDateTime(program.updatedAt)}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage ? (
        <ProgramEditCard workspaceId={ws} program={program} />
      ) : (
        <p className="text-sm text-muted-foreground">
          只读：你没有 affiliate:manage 权限，不能编辑该 Program。
        </p>
      )}
    </div>
  );
}
