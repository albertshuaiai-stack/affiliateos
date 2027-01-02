import { getCurrentLocale } from '@/i18n';

/** 4.3 枚举、状态机与展示标签（与后端 domain enum 对齐；状态机按设计 v2 §2.4）。 */

export const NETWORK_STATUSES = ['ACTIVE', 'ARCHIVED'] as const;
export const ACCOUNT_STATUSES = ['ACTIVE', 'DISABLED'] as const;
export const PROGRAM_STATUSES = ['ACTIVE', 'PAUSED', 'ENDED', 'ARCHIVED'] as const;
export const OFFER_STATUSES = ['ACTIVE', 'PAUSED', 'EXPIRED', 'ARCHIVED'] as const;
export const RULE_TYPES = ['PERCENTAGE', 'FIXED_AMOUNT', 'TIERED_PERCENTAGE'] as const;
export type RuleType = (typeof RULE_TYPES)[number];

/** 网络账号：ACTIVE ⇄ DISABLED */
export const ACCOUNT_STATUS_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['DISABLED'],
  DISABLED: ['ACTIVE'],
};

/** Program：ACTIVE→PAUSED/ENDED/ARCHIVED；PAUSED→ACTIVE/ENDED/ARCHIVED；ENDED→ARCHIVED；ARCHIVED 终态 */
export const PROGRAM_STATUS_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['PAUSED', 'ENDED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'ENDED', 'ARCHIVED'],
  ENDED: ['ARCHIVED'],
  ARCHIVED: [],
};

/** Offer：ACTIVE→PAUSED/EXPIRED/ARCHIVED；PAUSED→ACTIVE/EXPIRED/ARCHIVED；EXPIRED→ARCHIVED；ARCHIVED 终态 */
export const OFFER_STATUS_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['PAUSED', 'EXPIRED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'EXPIRED', 'ARCHIVED'],
  EXPIRED: ['ARCHIVED'],
  ARCHIVED: [],
};

export const CREDENTIAL_STATUS_LABELS: Record<string, string> = {
  CONFIGURED: '已配置',
  NOT_CONFIGURED: '未配置',
};

export const SYNC_STATUS_LABELS: Record<string, string> = {
  NEVER_SYNCED: '未同步',
  SYNCING: '同步中',
  OK: '正常',
  FAILED: '失败',
};

export const RULE_TYPE_LABELS: Record<string, string> = {
  PERCENTAGE: '百分比',
  FIXED_AMOUNT: '固定金额',
  TIERED_PERCENTAGE: '阶梯百分比',
};

const CREDENTIAL_STATUS_LABELS_EN: Record<string, string> = {
  CONFIGURED: 'Configured',
  NOT_CONFIGURED: 'Not configured',
};

const SYNC_STATUS_LABELS_EN: Record<string, string> = {
  NEVER_SYNCED: 'Never synced',
  SYNCING: 'Syncing',
  OK: 'OK',
  FAILED: 'Failed',
};

const RULE_TYPE_LABELS_EN: Record<string, string> = {
  PERCENTAGE: 'Percentage',
  FIXED_AMOUNT: 'Fixed amount',
  TIERED_PERCENTAGE: 'Tiered percentage',
};

export function credentialStatusLabel(status: string): string {
  const map =
    getCurrentLocale() === 'zh-CN' ? CREDENTIAL_STATUS_LABELS : CREDENTIAL_STATUS_LABELS_EN;
  return map[status] ?? status;
}

export function syncStatusLabel(status: string): string {
  const map = getCurrentLocale() === 'zh-CN' ? SYNC_STATUS_LABELS : SYNC_STATUS_LABELS_EN;
  return map[status] ?? status;
}

export function ruleTypeLabel(type: string): string {
  const map = getCurrentLocale() === 'zh-CN' ? RULE_TYPE_LABELS : RULE_TYPE_LABELS_EN;
  return map[type] ?? type;
}

/** 当前状态 + 允许的下一状态（编辑表单的状态下拉选项；ARCHIVED 为终态，返回 [当前]）。 */
export function statusOptions(transitions: Record<string, string[]>, current: string): string[] {
  return [current, ...(transitions[current] ?? [])];
}
