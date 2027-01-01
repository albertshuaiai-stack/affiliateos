import { getCurrentLocale, type Locale } from '@/i18n';

/**
 * 状态/枚举 → 当前语言标签（设计 16 v1.4 §6.5/§6.6；词典 v1.2）。
 * 分表（不得共用 map）：
 * - STATUS_LABELS：普通状态/触发/来源/导出状态等；
 * - DATA_STATE_LABELS：dataState 四态（FINAL/PROVISIONAL/PARTIAL/UNKNOWN）；
 * - FLAG_LABELS：数据质量 flags（词典 v1.1：FX_MISSING…）——4.10 报表 meta.flags / 4.6.4 对账 flags；
 * - ANOMALY_RULE_LABELS：异常规则 ruleCode（MISSING_FX 与 flag FX_MISSING 是不同枚举！）；
 * - ANOMALY_STATUS_LABELS / SEVERITY_LABELS / METRIC_CODE_LABELS / RESOURCE_TYPE_LABELS（4.10.5 anomalies）。
 * 未知值回退原值（不丢信息）。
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

export const STATUS_LABELS_EN: Record<string, string> = {
  ACTIVE: 'Active',
  PAUSED: 'Paused',
  DRAFT: 'Draft',
  COMPLETED: 'Completed',
  ARCHIVED: 'Archived',
  DISABLED: 'Disabled',
  EXPIRED: 'Expired',
  ENDED: 'Ended',
  REVOKED: 'Revoked',
  QUEUED: 'Queued',
  CLAIMED: 'Claimed',
  EXECUTING: 'Executing',
  SUCCEEDED: 'Succeeded',
  FAILED: 'Failed',
  DEAD: 'Dead',
  CANCELLED: 'Cancelled',
  CONFIGURED: 'Configured',
  NOT_CONFIGURED: 'Not configured',
  NEVER_SYNCED: 'Never synced',
  SYNCING: 'Syncing',
  OK: 'OK',
  PENDING: 'Pending',
  RUNNING: 'Running',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  REVERSED: 'Reversed',
  MATCHED: 'Matched',
  UNMATCHED: 'Unmatched',
  AMBIGUOUS: 'Ambiguous',
  ATTRIBUTED: 'Attributed',
  UNATTRIBUTED: 'Unattributed',
  COMPLETE: 'Complete',
  FRESH: 'Fresh',
  STALE: 'Stale',
  DISCONNECTED: 'Disconnected',
  FLAGGED: 'Flagged',
  SUCCESS: 'Success',
  FAILURE: 'Failed',
  SUSPENDED: 'Suspended',
  REMOVED: 'Removed',
  ACCEPTED: 'Accepted',
  PENDING_ACCEPTANCE: 'Pending acceptance',
  SCHEDULED_INCREMENTAL: 'Scheduled incremental',
  SCHEDULED_NIGHTLY: 'Scheduled nightly',
  MANUAL: 'Manual',
  BACKFILL: 'Backfill',
  EVENT: 'Event-triggered',
  ALL: 'All sources',
};

/** dataState 四态（4.10；词典 v1.2）。 */
export const DATA_STATE_LABELS: Record<string, string> = {
  UNKNOWN: '未知',
  PROVISIONAL: '暂定',
  FINAL: '最终',
  PARTIAL: '部分',
};
export const DATA_STATE_LABELS_EN: Record<string, string> = {
  UNKNOWN: 'Unknown',
  PROVISIONAL: 'Provisional',
  FINAL: 'Final',
  PARTIAL: 'Partial',
};

/** 数据质量 flags（词典 v1.1：4.10 报表 6 + 4.6.4 对账 5；不出现 MISSING_FX/旧 flags）。 */
export const FLAG_LABELS: Record<string, string> = {
  FX_MISSING: '汇率缺失',
  MULTI_CURRENCY: '多币种',
  MISSING_MAPPING: '缺少映射',
  MISSING_METRICS: '缺少花费数据',
  NO_COST_CURRENCY: '缺少费用币种',
  UNMATCHED_EXCLUDED: '含未归因转化（已排除）',
  // 词典 v1.15（B0 新 2）
  MISSING_ORDER_AMOUNT: '订单金额缺失（待定价）',
  AMOUNT_UNAVAILABLE: '金额不可得（待定价）',
  STATUS_RESTATED: '状态被冲正',
  BEFORE_CUTOFF: '未过截止时间',
  PARTIAL_DAY: '当日数据不完整',
  STALE_FEED: '数据陈旧',
  DISCONNECTED_ACCOUNT: '账户已断开',
};
export const FLAG_LABELS_EN: Record<string, string> = {
  FX_MISSING: 'Missing FX rate',
  MULTI_CURRENCY: 'Multiple currencies',
  MISSING_MAPPING: 'Missing mapping',
  MISSING_METRICS: 'Missing spend data',
  NO_COST_CURRENCY: 'Missing cost currency',
  UNMATCHED_EXCLUDED: 'Unattributed conversions excluded',
  MISSING_ORDER_AMOUNT: 'Order amount missing (pending pricing)',
  AMOUNT_UNAVAILABLE: 'Amount unavailable (pending pricing)',
  STATUS_RESTATED: 'Status reversed',
  BEFORE_CUTOFF: 'Before cutoff',
  PARTIAL_DAY: 'Partial day data',
  STALE_FEED: 'Stale feed',
  DISCONNECTED_ACCOUNT: 'Account disconnected',
};

/** 异常规则 ruleCode（4.10.5；词典 v1.2 封版：MISSING_FX 汇率缺失/Missing FX，与 flag FX_MISSING 分表）。 */
export const ANOMALY_RULE_LABELS: Record<string, string> = {
  REVENUE_DROP: '收入下降',
  SPEND_SPIKE: '花费激增',
  ZERO_CONVERSION: '零转化',
  MISSING_FX: '汇率缺失',
  STALE_SOURCE: '数据陈旧',
};
export const ANOMALY_RULE_LABELS_EN: Record<string, string> = {
  REVENUE_DROP: 'Revenue drop',
  SPEND_SPIKE: 'Spend spike',
  ZERO_CONVERSION: 'Zero conversions',
  MISSING_FX: 'Missing FX',
  STALE_SOURCE: 'Stale source',
};

/** 异常状态（值 = ACKNOWLEDGED，非 ACK）。 */
export const ANOMALY_STATUS_LABELS: Record<string, string> = {
  OPEN: '待确认',
  ACKNOWLEDGED: '已确认',
  RESOLVED: '已解决',
  DISMISSED: '已忽略',
};
export const ANOMALY_STATUS_LABELS_EN: Record<string, string> = {
  OPEN: 'Open',
  ACKNOWLEDGED: 'Acknowledged',
  RESOLVED: 'Resolved',
  DISMISSED: 'Dismissed',
};

export const SEVERITY_LABELS: Record<string, string> = { LOW: '低', MEDIUM: '中', HIGH: '高' };
export const SEVERITY_LABELS_EN: Record<string, string> = {
  LOW: 'Low',
  MEDIUM: 'Medium',
  HIGH: 'High',
};

export const METRIC_CODE_LABELS: Record<string, string> = {
  commission_approved: '已批准佣金',
  cost_amount: '花费',
  conversions_approved: '已批准转化数',
};
export const METRIC_CODE_LABELS_EN: Record<string, string> = {
  commission_approved: 'Approved commission',
  cost_amount: 'Spend',
  conversions_approved: 'Approved conversions',
};

/** 归因级别 attribution_level（词典 v1.15 §5.3.1；与 flags、anomalyRule 分表）。 */
export const ATTRIBUTION_LEVEL_LABELS: Record<string, string> = {
  CLICK: '点击级',
  CAMPAIGN: 'Campaign 级',
  UNMATCHED: '未匹配',
};
export const ATTRIBUTION_LEVEL_LABELS_EN: Record<string, string> = {
  CLICK: 'Click',
  CAMPAIGN: 'Campaign',
  UNMATCHED: 'Unmatched',
};

export const RESOURCE_TYPE_LABELS: Record<string, string> = { ANALYTICS_ANOMALY: '异常' };
export const RESOURCE_TYPE_LABELS_EN: Record<string, string> = { ANALYTICS_ANOMALY: 'Anomaly' };

export const ROLE_LABELS: Record<string, string> = {
  OWNER: '所有者',
  ADMIN: '管理员',
  MEMBER: '成员',
};
export const ROLE_LABELS_EN: Record<string, string> = {
  OWNER: 'Owner',
  ADMIN: 'Admin',
  MEMBER: 'Member',
};

function pick(
  zh: Record<string, string>,
  en: Record<string, string>,
  value: string,
  locale?: Locale,
): string {
  const map = (locale ?? getCurrentLocale()) === 'zh-CN' ? zh : en;
  return map[value] ?? value;
}

export function statusLabel(status: string, locale?: Locale): string {
  const direct = pick(STATUS_LABELS, STATUS_LABELS_EN, status, locale);
  if (direct !== status) return direct;
  // 兼容：通用状态查询也接受 dataState 四态（FINAL/PROVISIONAL/PARTIAL/UNKNOWN；分表但同属状态标签族）；
  // 不向 flags / anomaly 分表回退（rule MISSING_FX ≠ flag FX_MISSING）。
  if (status in DATA_STATE_LABELS) return dataStateLabel(status, locale);
  return status;
}

/** 徽标文案：当前语言标签（原值放 title / 技术详情；设计 v1.3 §6.3 + v1.4 双语）。 */
export function statusBadgeText(status: string, locale?: Locale): string {
  return statusLabel(status, locale);
}

export function roleLabel(code: string, locale?: Locale): string {
  return pick(ROLE_LABELS, ROLE_LABELS_EN, code, locale);
}

export function dataStateLabel(state: string, locale?: Locale): string {
  return pick(DATA_STATE_LABELS, DATA_STATE_LABELS_EN, state, locale);
}

/** 数据质量 flags（不要传异常规则；异常规则用 anomalyRuleLabel）。 */
export function flagLabel(flag: string, locale?: Locale): string {
  return pick(FLAG_LABELS, FLAG_LABELS_EN, flag, locale);
}

export function anomalyRuleLabel(rule: string, locale?: Locale): string {
  return pick(ANOMALY_RULE_LABELS, ANOMALY_RULE_LABELS_EN, rule, locale);
}

export function anomalyStatusLabel(status: string, locale?: Locale): string {
  return pick(ANOMALY_STATUS_LABELS, ANOMALY_STATUS_LABELS_EN, status, locale);
}

export function severityLabel(severity: string, locale?: Locale): string {
  return pick(SEVERITY_LABELS, SEVERITY_LABELS_EN, severity, locale);
}

export function metricCodeLabel(code: string, locale?: Locale): string {
  return pick(METRIC_CODE_LABELS, METRIC_CODE_LABELS_EN, code, locale);
}

export function resourceTypeLabel(code: string, locale?: Locale): string {
  return pick(RESOURCE_TYPE_LABELS, RESOURCE_TYPE_LABELS_EN, code, locale);
}

/** 归因级别（不要传 flags/异常规则；分表）。 */
export function attributionLevelLabel(level: string, locale?: Locale): string {
  return pick(ATTRIBUTION_LEVEL_LABELS, ATTRIBUTION_LEVEL_LABELS_EN, level, locale);
}
