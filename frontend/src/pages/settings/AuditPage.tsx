import { useEffect, useState, type FormEvent } from 'react';
import { useParams } from 'react-router';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { listAuditLogs, type AuditLog } from '@/api/members';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingState } from '@/components/feedback/LoadingState';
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
      <p className="text-sm text-muted-foreground">
        审计日志为只读；记录成员/角色/邀请与业务模块的操作（后端已脱敏）。时间范围按 ISO-8601
        时刻过滤（如 2026-12-30T00:00:00Z）。
      </p>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={applyFilters} className="flex flex-wrap items-end gap-3">
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">动作</span>
              <Input
                aria-label="按动作筛选"
                className="h-8 w-52"
                placeholder="如 workspace.member.roles_updated"
                value={draft.action}
                onChange={(event) => setDraft({ ...draft, action: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">操作人 ID</span>
              <Input
                aria-label="按操作人筛选"
                className="h-8 w-40"
                value={draft.actorUserId}
                onChange={(event) => setDraft({ ...draft, actorUserId: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">资源类型</span>
              <Input
                aria-label="按资源类型筛选"
                className="h-8 w-32"
                placeholder="如 membership"
                value={draft.resourceType}
                onChange={(event) => setDraft({ ...draft, resourceType: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">资源 ID</span>
              <Input
                aria-label="按资源 ID 筛选"
                className="h-8 w-36"
                value={draft.resourceId}
                onChange={(event) => setDraft({ ...draft, resourceId: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">结果</span>
              <Select
                aria-label="按结果筛选"
                className="h-8 w-28"
                value={draft.outcome}
                onChange={(event) => setDraft({ ...draft, outcome: event.target.value })}
              >
                <option value="">全部</option>
                <option value="SUCCESS">成功</option>
                <option value="FAILURE">失败</option>
              </Select>
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">开始时间（可选）</span>
              <Input
                aria-label="开始时间"
                className="h-8 w-52"
                placeholder="2026-12-30T00:00:00Z"
                value={draft.from}
                onChange={(event) => setDraft({ ...draft, from: event.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">结束时间（可选）</span>
              <Input
                aria-label="结束时间"
                className="h-8 w-52"
                placeholder="2026-12-31T00:00:00Z"
                value={draft.to}
                onChange={(event) => setDraft({ ...draft, to: event.target.value })}
              />
            </label>
            <Button type="submit" size="sm">
              应用筛选
            </Button>
            {hasFilter ? (
              <Button type="button" size="sm" variant="outline" onClick={clearFilters}>
                清除筛选
              </Button>
            ) : null}
          </form>
        </CardContent>
      </Card>

      {listQuery.isPending ? (
        <LoadingState label="正在加载审计日志…" />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : '加载审计日志失败'}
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
                      <TableHead>时间</TableHead>
                      <TableHead>操作人</TableHead>
                      <TableHead>动作</TableHead>
                      <TableHead>资源</TableHead>
                      <TableHead>结果</TableHead>
                      <TableHead>摘要</TableHead>
                      <TableHead>操作</TableHead>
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
                            title="没有匹配的审计记录"
                            description="可以调整筛选条件或清除筛选后重试。"
                            action={
                              <Button size="sm" variant="outline" onClick={clearFilters}>
                                清除筛选
                              </Button>
                            }
                          />
                        ) : (
                          <EmptyState
                            title="暂无审计记录"
                            description="成员、角色、邀请与业务模块的写操作会记录在这里；产生操作后刷新查看。"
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
                    刷新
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
            {expanded ? '收起详情' : '查看详情'}
          </Button>
        </TableCell>
      </TableRow>
      {expanded ? (
        <TableRow>
          <TableCell colSpan={7}>
            <div className="space-y-2 text-xs">
              <div className="font-medium text-sm">操作详情</div>
              <div className="grid gap-2 sm:grid-cols-2">
                <div>
                  <div className="text-muted-foreground">记录 ID</div>
                  <div className="font-mono break-all">{log.id}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">关联 ID / 代理运行 ID</div>
                  <div className="font-mono break-all">
                    {textOrDash(log.correlationId)} / {textOrDash(log.agentRunId)}
                  </div>
                </div>
                <div>
                  <div className="text-muted-foreground">IP 地址</div>
                  <div className="font-mono break-all">{textOrDash(log.ipAddress)}</div>
                </div>
                <div>
                  <div className="text-muted-foreground">User-Agent</div>
                  <div className="break-all">{textOrDash(log.userAgent)}</div>
                </div>
              </div>
              <div>
                <div className="text-muted-foreground">附加信息（只读）</div>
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
