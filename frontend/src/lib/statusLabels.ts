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
  // 4.10.4 数据状态四态（UNKNOWN/PROVISIONAL/PARTIAL 已在上方；FINAL 补此）
  FINAL: '最终',
  // 4.10.4 数据质量 flags（词典 v1.1 封版，中文 label 按小架定稿；不出现 MISSING_FX/旧 flags）
  // 4.10 报表 meta.flags 仅 6 个（overview→daily；timeseries/performance→campaign_metrics，按所选数据集并集）；其余 5 个为 4.6.4 对账用
  FX_MISSING: '汇率缺失',
  MULTI_CURRENCY: '多币种',
  MISSING_MAPPING: '缺少映射',
  MISSING_METRICS: '缺少花费数据',
  NO_COST_CURRENCY: '缺少费用币种',
  UNMATCHED_EXCLUDED: '含未归因转化（已排除）',
  STATUS_RESTATED: '状态被冲正',
  BEFORE_CUTOFF: '未过截止时间',
  PARTIAL_DAY: '当日数据不完整',
  STALE_FEED: '数据陈旧',
  DISCONNECTED_ACCOUNT: '账户已断开',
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
