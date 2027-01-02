import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { Link, useParams } from 'react-router';
import { useForm } from 'react-hook-form';
import { localizedZodResolver } from '@/i18n/zodResolver';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getProgram, updateProgram, type Program } from '@/api/affiliate';
import { isApiError } from '@/api/problem';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { MissingResource } from '@/components/feedback/MissingResource';
import { useToast } from '@/components/feedback/Toast';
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
import { statusLabel } from '@/lib/statusLabels';

function ProgramEditCard({ workspaceId, program }: { workspaceId: string; program: Program }) {
  const { t } = useI18n();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [submitting, setSubmitting] = useState(false);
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
    resolver: localizedZodResolver(programUpdateSchema),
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
      toast.success(t('affiliate.offer.saved'));
    } catch (error) {
      setSubmitError(isApiError(error) ? error.message : t('affiliate.common.saveFailed'));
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
      toast.success(t('affiliate.offer.savedArchive'));
    } catch (error) {
      setArchiveError(isApiError(error) ? error.message : t('affiliate.common.archiveFailed'));
    } finally {
      setArchiving(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base font-semibold">{t('affiliate.programDetail.editTitle')}</h2>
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
            <Label htmlFor="program-edit-name">{t('affiliate.programs.field.name')}</Label>
            <Input
              id="program-edit-name"
              maxLength={200}
              aria-invalid={errors.name ? true : undefined}
              aria-describedby={errors.name ? 'program-edit-name-error' : undefined}
              {...register('name')}
            />
            {errors.name ? (
              <p id="program-edit-name-error" role="alert" className="text-xs text-destructive">
                {errors.name.message}
              </p>
            ) : null}
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-status">{t('affiliate.common.status')}</Label>
            <Select id="program-edit-status" {...register('status')}>
              {options.map((option) => (
                <option key={option} value={option}>
                  {statusLabel(option)}
                </option>
              ))}
            </Select>
            <p className="text-xs text-muted-foreground">
              {t('affiliate.programDetail.statusHint')}
            </p>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-advertiser">
              {t('affiliate.programs.field.advertiser')}
            </Label>
            <Input id="program-edit-advertiser" maxLength={200} {...register('advertiserName')} />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="program-edit-url">Program URL</Label>
            <Input
              id="program-edit-url"
              maxLength={2048}
              placeholder="https://"
              aria-invalid={errors.programUrl ? true : undefined}
              aria-describedby={errors.programUrl ? 'program-edit-url-error' : undefined}
              {...register('programUrl')}
            />
            {errors.programUrl ? (
              <p id="program-edit-url-error" role="alert" className="text-xs text-destructive">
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
          <div className="flex flex-wrap items-center gap-2 sm:col-span-2">
            <Button type="submit" loading={submitting}>
              {t('affiliate.common.save')}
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
                {t('affiliate.programDetail.archive')}
              </Button>
            ) : (
              <span className="text-xs text-muted-foreground">
                {t('affiliate.rule.archivedToast')}
              </span>
            )}
          </div>
        </form>
      </CardContent>
      <ConfirmDialog
        open={confirmOpen}
        title={t('affiliate.programDetail.archiveConfirmTitle')}
        description={t('affiliate.programDetail.archiveConfirmDesc')}
        confirmLabel={t('affiliate.common.archive')}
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
  const { t } = useI18n();
  const { ws = '', programId = '' } = useParams<{ ws: string; programId: string }>();
  const canManage = useCan('affiliate:manage');
  const query = useQuery({
    queryKey: queryKeys.affiliate.program(ws, programId),
    queryFn: () => getProgram(ws, programId),
  });

  if (query.isPending) return <PageSkeleton label={t('affiliate.programDetail.loading')} />;
  if (query.isError) {
    const error = query.error;
    if (isApiError(error) && (error.status === 403 || error.status === 404)) {
      return (
        <MissingResource
          title={t('affiliate.programDetail.notFoundTitle')}
          description={t('affiliate.programDetail.notFoundDesc')}
          backTo={`/w/${ws}/affiliate/programs`}
          backLabel={t('affiliate.programDetail.back')}
        />
      );
    }
    return (
      <ErrorState
        message={isApiError(error) ? error.message : t('affiliate.programDetail.loadFailed')}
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
        {t('affiliate.programDetail.backArrow')}
      </Link>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">{program.name}</h1>
        <StatusBadge status={program.status} />
        <span className="font-mono text-xs text-muted-foreground">{program.networkCode}</span>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>
            <h2 className="text-base font-semibold">{t('affiliate.common.basic')}</h2>
          </CardTitle>
        </CardHeader>
        <CardContent>
          <CardGrid>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.programs.col.external')}
              </dt>
              <dd className="font-mono text-xs">{textOrDash(program.externalProgramId)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.programs.col.advertiser')}
              </dt>
              <dd>{textOrDash(program.advertiserName)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">Program URL</dt>
              <dd className="break-all">{textOrDash(program.programUrl)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.accountDetail.field.networkCode')}
              </dt>
              <dd className="font-mono text-xs">{program.networkCode}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.common.source')}</dt>
              <dd>{textOrDash(program.source)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">
                {t('affiliate.common.networkAccountId')}
              </dt>
              <dd className="font-mono text-xs">{program.networkAccountId}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.common.createdAt')}</dt>
              <dd className="text-xs">{formatDateTime(program.createdAt)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('affiliate.common.updatedAt')}</dt>
              <dd className="text-xs">{formatDateTime(program.updatedAt)}</dd>
            </div>
          </CardGrid>
        </CardContent>
      </Card>

      {canManage ? (
        <ProgramEditCard workspaceId={ws} program={program} />
      ) : (
        <p className="text-sm text-muted-foreground">{t('affiliate.programDetail.readOnly')}</p>
      )}
    </div>
  );
}
