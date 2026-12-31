import { useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  listMembers,
  reactivateMember,
  removeMember,
  suspendMember,
  updateMemberRoles,
  type Member,
} from '@/api/members';
import { isApiError } from '@/api/problem';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { useToast } from '@/components/feedback/Toast';
import { StatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { Dialog } from '@/components/ui/dialog';
import { Pagination } from '@/components/Pagination';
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
import { useAuthMe } from '@/features/auth/useAuthMe';
import { useCan } from '@/features/workspace/workspace-context';
import { useI18n } from '@/i18n/useI18n';
import type { MessageKey } from '@/i18n';
import { formatDateTime } from '@/lib/format';
import { queryKeys } from '@/lib/queryKeys';
import { roleLabel } from '@/lib/statusLabels';
import { useUrlQuery } from '@/lib/url-state';

const ALL_ROLES = ['OWNER', 'ADMIN', 'MEMBER'] as const;

type TFn = (key: MessageKey, params?: Record<string, string | number>) => string;

/** 409 LAST_OWNER_PROTECTION → 当前语言（其它错误用后端 message / fallback）。 */
function memberError(error: unknown, fallback: string, t: TFn): string {
  if (isApiError(error)) {
    if (error.code === 'LAST_OWNER_PROTECTION') return t('members.err.lastOwner');
    if (error.code === 'INVALID_WORKSPACE_MEMBER_STATE') {
      return t('members.err.state');
    }
    return error.message || fallback;
  }
  return fallback;
}

type RowAction = { kind: 'suspend' | 'reactivate' | 'remove' | 'leave'; member: Member };

/**
 * 成员与角色（`/settings/members`；读 members:read、写 members:manage、角色 roles:manage）：
 * 列表（分页/含已移除）→ 暂停/恢复（低影响确认）、移除/离开（高影响确认+勾选）、角色替换（对话框多选，全量替换）；
 * 末位所有者保护：409 LAST_OWNER_PROTECTION → 「至少保留一名所有者。」
 */
export function MembersPage() {
  const { t, locale } = useI18n();
  const { ws = '' } = useParams<{ ws: string }>();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  const me = useAuthMe();
  const myUserId = me.data?.userId ?? '';
  const canManage = useCan('members:manage');
  const canManageRoles = useCan('roles:manage');
  const { params, setQuery } = useUrlQuery();
  const page = Math.max(0, Number(params.get('page') ?? '0') || 0);
  const size = Math.min(100, Math.max(1, Number(params.get('size') ?? '20') || 20));
  const includeRemoved = params.get('includeRemoved') === '1';

  const [rowAction, setRowAction] = useState<RowAction | null>(null);
  const [actionPending, setActionPending] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [roleTarget, setRoleTarget] = useState<Member | null>(null);
  const [roleDraft, setRoleDraft] = useState<string[]>([]);
  const [rolePending, setRolePending] = useState(false);
  const [roleError, setRoleError] = useState<string | null>(null);

  const listQuery = useQuery({
    queryKey: queryKeys.members.list(ws, { page, size, includeRemoved }),
    queryFn: () => listMembers(ws, { page, size, includeRemoved }),
    enabled: ws.length > 0,
    placeholderData: keepPreviousData,
  });

  const invalidateMembers = async () => {
    await queryClient.invalidateQueries({ queryKey: queryKeys.members.all(ws) });
    await queryClient.invalidateQueries({ queryKey: queryKeys.me(ws) });
  };

  const runAction = async () => {
    if (!rowAction) return;
    setActionPending(true);
    setActionError(null);
    try {
      if (rowAction.kind === 'suspend') {
        await suspendMember(ws, rowAction.member.userId);
        toast.success(t('members.toast.suspended'));
      } else if (rowAction.kind === 'reactivate') {
        await reactivateMember(ws, rowAction.member.userId);
        toast.success(t('members.toast.reactivated'));
      } else {
        await removeMember(ws, rowAction.member.userId);
        if (rowAction.kind === 'leave') {
          toast.success(t('members.toast.left'));
          setRowAction(null);
          await invalidateMembers();
          await queryClient.invalidateQueries({ queryKey: queryKeys.workspaces() });
          navigate('/choose-workspace');
          return;
        }
        toast.success(t('members.toast.removed'));
      }
      await invalidateMembers();
      setRowAction(null);
    } catch (error) {
      setActionError(memberError(error, t('members.err.failed'), t));
    } finally {
      setActionPending(false);
    }
  };

  const openRoleDialog = (member: Member) => {
    setRoleError(null);
    setRoleDraft(member.roles.map((role) => role.code));
    setRoleTarget(member);
  };

  const saveRoles = async () => {
    if (!roleTarget) return;
    if (roleDraft.length === 0) {
      setRoleError(t('members.err.rolesEmpty'));
      return;
    }
    setRolePending(true);
    setRoleError(null);
    try {
      await updateMemberRoles(ws, roleTarget.userId, roleDraft);
      await invalidateMembers();
      toast.success(t('members.toast.rolesUpdated'));
      setRoleTarget(null);
    } catch (error) {
      setRoleError(memberError(error, t('members.err.rolesFailed'), t));
    } finally {
      setRolePending(false);
    }
  };

  const list = listQuery.data;
  const total = list?.total ?? 0;
  const totalPages = Math.max(1, Math.ceil(total / size));

  const actionMeta = (() => {
    if (!rowAction) return null;
    const name = rowAction.member.displayName || rowAction.member.email;
    if (rowAction.kind === 'suspend') {
      return {
        title: t('members.confirm.suspend.title'),
        description: t('members.confirm.suspend.desc', { name }),
        confirmLabel: t('members.action.suspend'),
        danger: false,
        acknowledge: false,
      };
    }
    if (rowAction.kind === 'reactivate') {
      return {
        title: t('members.confirm.reactivate.title'),
        description: t('members.confirm.reactivate.desc', { name }),
        confirmLabel: t('members.action.reactivate'),
        danger: false,
        acknowledge: false,
      };
    }
    if (rowAction.kind === 'leave') {
      return {
        title: t('members.confirm.leave.title'),
        description: t('members.confirm.leave.desc'),
        confirmLabel: t('members.confirm.leave.confirmLabel'),
        danger: true,
        acknowledge: true,
      };
    }
    return {
      title: t('members.confirm.remove.title'),
      description: t('members.confirm.remove.desc', { name }),
      confirmLabel: t('members.confirm.remove.confirmLabel'),
      danger: true,
      acknowledge: true,
    };
  })();

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-muted-foreground">{t('members.desc')}</p>
        {canManage ? (
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              className="h-4 w-4"
              checked={includeRemoved}
              onChange={(event) =>
                setQuery({ includeRemoved: event.target.checked ? '1' : null, page: null })
              }
            />
            <span>{t('members.includeRemoved')}</span>
          </label>
        ) : null}
      </div>

      {listQuery.isPending ? (
        <PageSkeleton label={t('members.loading')} />
      ) : listQuery.isError ? (
        <ErrorState
          message={isApiError(listQuery.error) ? listQuery.error.message : t('members.loadFailed')}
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
                      <TableHead>{t('members.col.displayName')}</TableHead>
                      <TableHead>{t('members.col.email')}</TableHead>
                      <TableHead>{t('members.col.roles')}</TableHead>
                      <TableHead>{t('members.col.status')}</TableHead>
                      <TableHead>{t('members.col.joinedAt')}</TableHead>
                      <TableHead>{t('members.col.actions')}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {list && list.items.length > 0 ? (
                      list.items.map((member) => {
                        const self = myUserId !== '' && member.userId === myUserId;
                        const removed = member.status === 'REMOVED';
                        return (
                          <TableRow key={member.userId}>
                            <TableCell>
                              <span className="font-medium">{member.displayName || '—'}</span>
                              {self ? (
                                <span className="ml-1 text-xs text-muted-foreground">
                                  {t('members.me')}
                                </span>
                              ) : null}
                            </TableCell>
                            <TableCell>
                              <span
                                className="inline-block max-w-[220px] truncate align-bottom"
                                title={member.email}
                              >
                                {member.email}
                              </span>
                            </TableCell>
                            <TableCell>
                              <div className="flex flex-wrap gap-1">
                                {member.roles.map((role) => (
                                  <span
                                    key={role.code}
                                    className="rounded bg-muted px-1.5 py-0.5 text-xs text-foreground"
                                  >
                                    {roleLabel(role.code, locale)}
                                  </span>
                                ))}
                              </div>
                            </TableCell>
                            <TableCell>
                              <StatusBadge status={member.status} />
                            </TableCell>
                            <TableCell className="whitespace-nowrap">
                              {formatDateTime(member.joinedAt)}
                            </TableCell>
                            <TableCell>
                              {removed ? (
                                <span className="text-xs text-muted-foreground">
                                  {t('members.removed')}
                                </span>
                              ) : canManage ? (
                                <div className="flex flex-wrap gap-2">
                                  {member.status === 'ACTIVE' ? (
                                    <Button
                                      size="sm"
                                      variant="outline"
                                      onClick={() => {
                                        setActionError(null);
                                        setRowAction({ kind: 'suspend', member });
                                      }}
                                    >
                                      {t('members.action.suspend')}
                                    </Button>
                                  ) : null}
                                  {member.status === 'SUSPENDED' ? (
                                    <Button
                                      size="sm"
                                      variant="outline"
                                      onClick={() => {
                                        setActionError(null);
                                        setRowAction({ kind: 'reactivate', member });
                                      }}
                                    >
                                      {t('members.action.reactivate')}
                                    </Button>
                                  ) : null}
                                  {canManageRoles ? (
                                    <Button
                                      size="sm"
                                      variant="outline"
                                      onClick={() => openRoleDialog(member)}
                                    >
                                      {t('members.action.roles')}
                                    </Button>
                                  ) : null}
                                  {self ? (
                                    <Button
                                      size="sm"
                                      variant="outline"
                                      onClick={() => {
                                        setActionError(null);
                                        setRowAction({ kind: 'leave', member });
                                      }}
                                    >
                                      {t('members.action.leave')}
                                    </Button>
                                  ) : (
                                    <Button
                                      size="sm"
                                      variant="destructive"
                                      onClick={() => {
                                        setActionError(null);
                                        setRowAction({ kind: 'remove', member });
                                      }}
                                    >
                                      {t('members.action.remove')}
                                    </Button>
                                  )}
                                </div>
                              ) : self && member.status === 'ACTIVE' ? (
                                // 4-C：self-leave 免 members:manage（同一 remove 端点，userId==actor）→ 无管理权限的本人也可离开
                                <Button
                                  size="sm"
                                  variant="outline"
                                  onClick={() => {
                                    setActionError(null);
                                    setRowAction({ kind: 'leave', member });
                                  }}
                                >
                                  {t('members.action.leave')}
                                </Button>
                              ) : (
                                <span className="text-xs text-muted-foreground">
                                  {t('members.readOnly')}
                                </span>
                              )}
                            </TableCell>
                          </TableRow>
                        );
                      })
                    ) : (
                      <TableEmpty colSpan={6}>
                        <EmptyState
                          title={t('members.emptyTitle')}
                          description={t('members.emptyDesc')}
                        />
                      </TableEmpty>
                    )}
                  </TableBody>
                </Table>
              </TableWrapper>
              {list ? (
                <Pagination
                  page={page}
                  size={size}
                  total={total}
                  totalPages={totalPages}
                  onPageChange={(nextPage) => setQuery({ page: String(nextPage) })}
                  onSizeChange={(nextSize) => setQuery({ size: String(nextSize), page: null })}
                />
              ) : null}
            </CardContent>
          </Card>
        </>
      )}

      <ConfirmDialog
        open={rowAction !== null && actionMeta !== null}
        title={actionMeta?.title ?? ''}
        description={actionMeta?.description}
        confirmLabel={actionMeta?.confirmLabel}
        danger={actionMeta?.danger}
        acknowledge={actionMeta?.acknowledge}
        pending={actionPending}
        error={actionError}
        onCancel={() => {
          if (actionPending) return;
          setRowAction(null);
          setActionError(null);
        }}
        onConfirm={() => {
          void runAction();
        }}
      />

      <Dialog
        open={roleTarget !== null}
        onClose={() => {
          if (rolePending) return;
          setRoleTarget(null);
          setRoleError(null);
        }}
        labelledBy="member-roles-title"
        pending={rolePending}
      >
        <h2 id="member-roles-title" className="text-base font-semibold">
          {t('members.rolesDialog.title')}
        </h2>
        <p className="mt-2 text-sm text-muted-foreground">
          {t('members.rolesDialog.desc', {
            name: roleTarget?.displayName || roleTarget?.email || '',
          })}
        </p>
        <div className="mt-3 space-y-2">
          {ALL_ROLES.map((code) => (
            <label key={code} className="flex items-center gap-2 text-sm">
              <input
                type="checkbox"
                className="h-4 w-4"
                checked={roleDraft.includes(code)}
                disabled={rolePending}
                onChange={(event) => {
                  const next = event.target.checked
                    ? [...roleDraft, code]
                    : roleDraft.filter((item) => item !== code);
                  setRoleDraft(next);
                }}
              />
              <span>{roleLabel(code, locale)}</span>
            </label>
          ))}
        </div>
        {roleError ? (
          <p
            role="alert"
            className="mt-3 rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            {roleError}
          </p>
        ) : null}
        <div className="mt-4 flex justify-end gap-2">
          <Button
            variant="outline"
            disabled={rolePending}
            onClick={() => {
              setRoleTarget(null);
              setRoleError(null);
            }}
          >
            {t('members.rolesDialog.cancel')}
          </Button>
          <Button loading={rolePending} onClick={() => void saveRoles()}>
            {t('members.rolesDialog.save')}
          </Button>
        </div>
      </Dialog>
    </div>
  );
}
