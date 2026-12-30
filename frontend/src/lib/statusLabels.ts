/**
 * 状态枚举 → 中文标签（设计 §6.5：状态枚举保留英文原值 + 中文标签；界面徽标/说明统一走这里）。
 * 未知状态退回原值，保证新增枚举不破版。
 */
export const STATUS_LABELS: Record<string, string> = {
  ACTIVE: '启用中',
  PAUSED: '已暂停',
  DRAFT: '草稿',
  COMPLETED: '已完成',
  ARCHIVED: '已归档',
  DISABLED: '已停用',
  EXPIRED: '已过期',
  ENDED: '已结束',
  REVOKED: '已吊销',
  QUEUED: '排队中',
  CLAIMED: '已领取',
  EXECUTING: '执行中',
  SUCCEEDED: '成功',
  FAILED: '失败',
  DEAD: '已终止',
  CANCELLED: '已取消',
  CONFIGURED: '已配置',
  NOT_CONFIGURED: '未配置',
  NEVER_SYNCED: '未同步',
  SYNCING: '同步中',
  OK: '正常',
  PENDING: '待处理',
  RUNNING: '运行中',
  APPROVED: '已批准',
  REJECTED: '已拒绝',
  REVERSED: '已冲正',
  MATCHED: '已匹配',
  UNMATCHED: '未匹配',
  AMBIGUOUS: '待确认',
  ATTRIBUTED: '已归因',
  UNATTRIBUTED: '未归因',
  COMPLETE: '完整',
  PROVISIONAL: '暂定',
  PARTIAL: '部分',
  UNKNOWN: '未知',
  FRESH: '最新',
  STALE: '过期',
  DISCONNECTED: '已断开',
  FLAGGED: '已标记',
  SUCCESS: '成功',
  FAILURE: '失败',
  SUSPENDED: '已暂停',
  REMOVED: '已移除',
  ACCEPTED: '已接受',
  PENDING_ACCEPTANCE: '待接受',
  SCHEDULED_INCREMENTAL: '定时增量',
  SCHEDULED_NIGHTLY: '定时夜间',
  MANUAL: '手动',
  BACKFILL: '回填',
  EVENT: '事件触发',
  ALL: '全部来源',
};

export function statusLabel(status: string): string {
  return STATUS_LABELS[status] ?? status;
}

/** 角色中文名（OWNER/ADMIN/MEMBER；未知角色退回原值，避免丢信息）。 */
export const ROLE_LABELS: Record<string, string> = {
  OWNER: '所有者',
  ADMIN: '管理员',
  MEMBER: '成员',
};

export function roleLabel(code: string): string {
  return ROLE_LABELS[code] ?? code;
}

/**
 * 徽标文案：只显示中文标签（设计 v1.3 §6.3：徽标正文去掉英文原值；原值只放 title / 技术详情）。
 * 未知状态退回原值，避免新枚举丢信息。
 */
export function statusBadgeText(status: string): string {
  return STATUS_LABELS[status] ?? status;
}
