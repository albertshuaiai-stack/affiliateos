import { useEffect, useState, type FormEvent } from 'react';
import { useParams } from 'react-router';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { listAuditLogs, type AuditLog } from '@/api/members';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { StatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Pagination } from '@/components/Pagination';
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
import { useI18n } from '@/i18n/useI18n';
import { formatDateTime, textOrDash } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { useUrlQuery } from '@/lib/url-state';

interface AuditDraft {
  action: string;
  actorUserId: string;
  resourceType: string;
  resourceId: string;
  outcome: string;
  from: string;
  to: string;
}

/**
 * 审计日志（`/settings/audit`；audit:read，仅 OWNER/ADMIN）：
 * 过滤（动作/操作人/资源类型/资源 ID/结果/时间范围〔ISO-8601 时刻〕）入 URL；分页（后端 page 0 起）；
 * 详情展开：metadata 只读 JSON + 关联 ID / IP / User-Agent（技术信息）；不显示 traceId。
 */
export function AuditPage() {
  const { t } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const { params, setQuery } = useUrlQuery();
  const action = params.get('action') ?? '';
  const actorUserId = params.get('actorUserId') ?? '';
  const resourceType = params.get('resourceType') ?? '';
  const resourceId = params.get('resourceId') ?? '';
  const outcome = params.get('outcome') ?? '';
  const from = params.get('from') ?? '';
  const to = params.get('to') ?? '';
  const page = Math.max(0, Number(params.get('page') ?? '0') || 0);
  const size = Math.min(100, Math.max(1, Number(params.get('size') ?? '20') || 20));
  const [expandedId, setExpandedId] = useState<string | null>(null);

  const readDraft = (): AuditDraft => ({
    action,
    actorUserId,
    resourceType,
    resourceId,
    outcome,
    from,
    to,
  });
  const [draft, setDraft] = useState<AuditDraft>(readDraft);
  useEffect(() => {
    setDraft({
      action: params.get('action') ?? '',
      actorUserId: params.get('actorUserId') ?? '',
      resourceType: params.get('resourceType') ?? '',
      resourceId: params.get('resourceId') ?? '',
      outcome: params.get('outcome') ?? '',
      from: params.get('from') ?? '',
      to: params.get('to') ?? '',
    });
  }, [params]);

  const listQuery = useQuery({
    queryKey: queryKeys.audit.list(ws, {
      action,
      actorUserId,
      resourceType,
      resourceId,
      outcome,
      from,
      to,
      page,
      size,
    }),
    queryFn: () =>
      listAuditLogs(ws, {
        action: action || undefined,
        actorUserId: actorUserId || undefined,
        resourceType: resourceType || undefined,
        resourceId: resourceId || undefined,
        outcome: outcome || undefined,
        from: from || undefined,
        to: to || undefined,
        page,
        size,
      }),
    enabled: ws.length > 0,
    placeholderData: keepPreviousData,
  });

  const applyFilters = (event: FormEvent) => {
    event.preventDefault();
    setQuery({
      action: draft.action.trim() || null,
      actorUserId: draft.actorUserId.trim() || null,
      resourceType: draft.resourceType.trim() || null,
      resourceId: draft.resourceId.trim() || null,
      outcome: draft.outcome || null,
      from: draft.from.trim() || null,
      to: draft.to.trim() || null,
      page: null,
    });
  };

  const clearFilters = () => {
    setQuery({
      action: null,
      actorUserId: null,
      resourceType: null,
      resourceId: null,
      outcome: null,
      from: null,
      to: null,
      page: null,
      size: null,
    });
  };

  const hasFilter =
    action !== '' ||
    actorUserId !== '' ||
    resourceType !== '' ||
    resourceId !== '' ||
    outcome !== '' ||
    from !== '' ||
    to !== '';

  const list = listQuery.data;
  const total = list?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));

  const summaryOf = (log: AuditLog): string => {
    const metadata = log.metadata ?? {};
    const keys = Object.keys(metadata);
    if (keys.length === 0) return '—';
    const text = JSON.stringify(metadata);
    return text.length > 60 ? `${text.slice(0, 60)}…` : text;
  };

  return (
    <div className="space-y-4">
      <p className="text-sm text-muted-foreground">{t('audit.desc')}</p>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={applyFilters} className="flex flex-wrap items-end gap-3">
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('audit.filter.action')}</span>
              <Input
                aria-label={t('audit.filter.actionAria')}
                className="h-8 w-52"
                placeholder={t('audit.filter.actionPlaceholder')}
                value={draft.action}
                onChange={(event) => setDraft({ ...draft, action: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('audit.filter.actor')}</span>
              <Input
                aria-label={t('audit.filter.actorAria')}
                className="h-8 w-40"
                value={draft.actorUserId}
                onChange={(event) => setDraft({ ...draft, actorUserId: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">
                {t('audit.filter.resourceType')}
              </span>
              <Input
                aria-label={t('audit.filter.resourceTypeAria')}
                className="h-8 w-32"
                placeholder={t('audit.filter.resourceTypePlaceholder')}
                value={draft.resourceType}
                onChange={(event) => setDraft({ ...draft, resourceType: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('audit.filter.resourceId')}</span>
              <Input
                aria-label={t('audit.filter.resourceIdAria')}
                className="h-8 w-36"
                value={draft.resourceId}
                onChange={(event) => setDraft({ ...draft, resourceId: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('audit.filter.outcome')}</span>
              <Select
                aria-label={t('audit.filter.outcomeAria')}
                className="h-8 w-28"
                value={draft.outcome}
                onChange={(event) => setDraft({ ...draft, outcome: event.target.value })}
              >
                <option value="">{t('audit.filter.outcomeAll')}</option>
                <option value="SUCCESS">{t('audit.filter.outcomeSuccess')}</option>
                <option value="FAILURE">{t('audit.filter.outcomeFailure')}</option>
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('audit.filter.from')}</span>
              <Input
                aria-label={t('audit.filter.fromAria')}
                className="h-8 w-52"
                placeholder="2026-12-30T00:00:00Z"
                value={draft.from}
                onChange={(event) => setDraft({ ...draft, from: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">{t('audit.filter.to')}</span>
              <Input
                aria-label={t('audit.filter.toAria')}
                className="h-8 w-52"
                placeholder="2026-12-31T00:00:00Z"
                value={draft.to}
                onChange={(event) => setDraft({ ...draft, to: event.target.value })}
              />
            </label>
            <Button type="submit" size="sm">
              {t('analytics.common.apply')}
            </Button>
            {hasFilter ? (
              <Button type="button" size="sm" variant="outline" onClick={clearFilters}>
                {t('analytics.common.clear')}
              </Button>
            ) : null}
          </form>
        </CardContent>
      </Card>

      {listQuery.isPending ? (
        <PageSkeleton label={t('audit.loading')} />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : t('audit.loadFailed')}
          code={isApiError(listQuery.error) ? listQuery.error.code : undefined}
          onRetry={() => {
            void listQuery.refetch();
          }}
        />
      ) : (
        <>
          <Card>
            <CardContent className="pt-6">
              <TableWrapper>
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead>{t('audit.col.time')}</TableHead>
                      <TableHead>{t('audit.col.actor')}</TableHead>
                      <TableHead>{t('audit.col.action')}</TableHead>
                      <TableHead>{t('audit.col.resource')}</TableHead>
                      <TableHead>{t('audit.col.outcome')}</TableHead>
                      <TableHead>{t('audit.col.summary')}</TableHead>
                      <TableHead>{t('audit.col.actions')}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {list && list.items.length > 0 ? (
                      list.items.map((log) => (
                        <FragmentRow
                          key={log.id}
                          log={log}
                          expanded={expandedId === log.id}
                          onToggle={() => setExpandedId(expandedId === log.id ? null : log.id)}
                          summary={summaryOf(log)}
                        />
                      ))
                    ) : (
                      <TableEmpty colSpan={7}>
                        {hasFilter ? (
                          <EmptyState
                            title={t('audit.emptyFilteredTitle')}
                            description={t('audit.emptyFilteredDesc')}
                            action={
                              <Button size="sm" variant="outline" onClick={clearFilters}>
                                {t('analytics.common.clear')}
                              </Button>
                            }
                          />
                        ) : (
                          <EmptyState
                            title={t('audit.emptyTitle')}
                            description={t('audit.emptyDesc')}
                          />
                        )}
                      </TableEmpty>
                    )}
                  </TableBody>
                </Table>
              </TableWrapper>
              {list ? (
                <div className="mt-2 flex flex-wrap items-center justify-between gap-2">
                  <Pagination
                    page={page}
                    size={size}
                    total={total}
                    totalPages={totalPages}
                    onPageChange={(nextPage) => setQuery({ page: String(nextPage) })}
                    onSizeChange={(nextSize) => setQuery({ size: String(nextSize), page: null })}
                  />
                  <Button
                    size="sm"
                    variant="outline"
                    onClick={() => {
                      void listQuery.refetch();
                    }}
                  >
                    {t('audit.refresh')}
                  </Button>
                </div>
              ) : null}
            </CardContent>
          </Card>
        </>
      )}
    </div>
  );
}

function FragmentRow({
  log,
  expanded,
  onToggle,
  summary,
}: {
  log: AuditLog;
  expanded: boolean;
  onToggle: () => void;
  summary: string;
}) {
  const { t } = useI18n();
  const metadata = log.metadata ?? {};
  return (
    <>
      <TableRow>
        <TableCell className="whitespace-nowrap">{formatDateTime(log.createdAt)}</TableCell>
        <TableCell>
          <div className="font-mono text-xs break-all">{textOrDash(log.actorUserId)}</div>
          <div className="text-xs text-muted-foreground">{textOrDash(log.actorType)}</div>
        </TableCell>
        <TableCell className="font-mono text-xs break-all">{log.action}</TableCell>
        <TableCell>
          <div>{textOrDash(log.resourceType)}</div>
          <div className="font-mono text-xs text-muted-foreground">
            {textOrDash(log.resourceId)}
          </div>
        </TableCell>
        <TableCell>
          <StatusBadge status={log.outcome ?? 'UNKNOWN'} />
        </TableCell>
        <TableCell className="max-w-[220px] truncate text-xs text-muted-foreground" title={summary}>
          {summary}
        </TableCell>
        <TableCell>
          <Button size="sm" variant="outline" onClick={onToggle}>
            {expanded ? t('audit.collapse') : t('audit.view')}
          </Button>
        </TableCell>
      </TableRow>
      {expanded ? (
        <TableRow>
          <TableCell colSpan={7}>
            <div className="space-y-2 text-xs">
              <div className="font-medium text-sm">{t('audit.detail')}</div>
              <div className="grid gap-2 sm:grid-cols-2">
                <div>
                  <div className="text-muted-foreground">{t('audit.recordId')}</div>
                  <div className="font-mono break-all">{log.id}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">{t('audit.correlation')}</div>
                  <div className="font-mono break-all">
                    {textOrDash(log.correlationId)} / {textOrDash(log.agentRunId)}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">{t('audit.ip')}</div>
                  <div className="font-mono break-all">{textOrDash(log.ipAddress)}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">User-Agent</div>
                  <div className="break-all">{textOrDash(log.userAgent)}</div>
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">{t('audit.meta')}</div>
                <pre className="mt-1 max-h-64 overflow-auto rounded border bg-card p-2 font-mono text-[11px] whitespace-pre-wrap">
                  {Object.keys(metadata).length > 0 ? JSON.stringify(metadata, null, 2) : '—'}
                </pre>
              </div>
            </div>
          </TableCell>
        </TableRow>
      ) : null}
    </>
  );
}
