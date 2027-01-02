import type { CampaignAction, DecimalValue } from '@/api/campaigns';
import { getCurrentLocale } from '@/i18n';

/** 4.4 Campaign（F3）枚举/状态机/展示辅助（与后端 domain 对齐，as-built）。 */

export const CAMPAIGN_STATUSES = ['DRAFT', 'ACTIVE', 'PAUSED', 'COMPLETED', 'ARCHIVED'] as const;

/** 后端允许的手动状态迁移（DRAFT→ACTIVE 只能由 register/launch 结果触发，不在此表）。 */
export const CAMPAIGN_TRANSITIONS: Record<string, string[]> = {
  DRAFT: ['ARCHIVED'],
  ACTIVE: ['PAUSED', 'COMPLETED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'COMPLETED', 'ARCHIVED'],
  COMPLETED: ['ARCHIVED'],
  ARCHIVED: [],
};

export const AD_GROUP_TRANSITIONS: Record<string, string[]> = {
  DRAFT: ['ARCHIVED'],
  ACTIVE: ['PAUSED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'ARCHIVED'],
  ARCHIVED: [],
};

export const TRACKING_LINK_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['DISABLED', 'ARCHIVED'],
  DISABLED: ['ACTIVE', 'ARCHIVED'],
  ARCHIVED: [],
};

export const PLACEMENT_TRANSITIONS: Record<string, string[]> = {
  ACTIVE: ['PAUSED', 'ARCHIVED'],
  PAUSED: ['ACTIVE', 'ARCHIVED'],
  ARCHIVED: [],
};

export const TARGET_TYPES = ['NONE', 'ROAS', 'CPA', 'EPC', 'REVENUE', 'CONVERSIONS'] as const;

export const TARGET_TYPE_LABELS: Record<string, string> = {
  NONE: '无',
  ROAS: 'ROAS',
  CPA: 'CPA',
  EPC: 'EPC',
  REVENUE: '收入',
  CONVERSIONS: '转化数',
};

export const PLACEMENT_TYPES = ['SEARCH', 'DISPLAY', 'SOCIAL', 'FEED', 'EMAIL', 'OTHER'] as const;

/** V17 种子（8 条；仅 ACTIVE 可选；实际列表以 GET /traffic-sources 为准）。 */
export const TRAFFIC_SOURCE_CODES = [
  'GOOGLE_ADS',
  'BING_ADS',
  'META',
  'TIKTOK',
  'PINTEREST',
  'EMAIL',
  'ORGANIC',
  'OTHER',
] as const;

/** 状态机允许的下一状态（下拉选项；不含当前态）。 */
export function statusOptions(transitions: Record<string, string[]>, status: string): string[] {
  return transitions[status] ?? [];
}

/** Campaign 是否可编辑（后端：COMPLETED / ARCHIVED 不可编辑 → 409 INVALID_CAMPAIGN_STATE）。 */
export function campaignEditable(status: string): boolean {
  return status === 'DRAFT' || status === 'ACTIVE' || status === 'PAUSED';
}

/** 金额/数值展示（BigDecimal 在 JSON 是数字；UI 只做字符串展示，不做算术）。 */
export function formatDecimal(value: DecimalValue | undefined): string {
  if (value === null || value === undefined || value === '') return '—';
  return String(value);
}

export function formatBudget(
  dailyBudget: DecimalValue | undefined,
  currency: string | null,
): string {
  if (dailyBudget === null || dailyBudget === undefined || dailyBudget === '') return '—';
  return `${String(dailyBudget)}${currency ? ` ${currency}` : ''}`;
}

const TARGET_TYPE_LABELS_EN: Record<string, string> = {
  NONE: 'None',
  ROAS: 'ROAS',
  CPA: 'CPA',
  EPC: 'EPC',
  REVENUE: 'Revenue',
  CONVERSIONS: 'Conversions',
};

export function targetTypeLabel(type: string): string {
  const map = getCurrentLocale() === 'zh-CN' ? TARGET_TYPE_LABELS : TARGET_TYPE_LABELS_EN;
  return map[type] ?? type;
}

export function formatTarget(
  targetType: string | null,
  targetValue: DecimalValue | undefined,
): string {
  if (!targetType || targetType === 'NONE') return '—';
  return `${targetTypeLabel(targetType)} ${formatDecimal(targetValue)}`;
}

/** 短链完整 URL：`window.location.origin + shortPath`（来自后端 shortPath=/api/v1/t/{shortCode}；不改写域名）。 */
export function absoluteShortUrl(shortPath: string): string {
  const origin = typeof window !== 'undefined' && window.location ? window.location.origin : '';
  return `${origin}${shortPath}`;
}

export interface CampaignActionMeta {
  label: string;
  title: string;
  description: string;
  danger: boolean;
  /** 高影响动作（完成 / 归档）：确认框需勾选「我已了解后果」 */
  acknowledge: boolean;
}

/** 状态动作按钮/确认文案（设计 §5.1 G：仅内部登记状态，不改 Google Ads 侧）。 */
export const CAMPAIGN_ACTION_META: Record<CampaignAction, CampaignActionMeta> = {
  pause: {
    label: '暂停',
    title: '暂停 Campaign？',
    description:
      '仅内部登记为暂停状态，不会改动 Google Ads 侧的投放；外部投放由投放执行服务或人工处理。',
    danger: false,
    acknowledge: false,
  },
  resume: {
    label: '恢复',
    title: '恢复 Campaign？',
    description: '仅内部登记为启用状态，不会改动 Google Ads 侧。',
    danger: false,
    acknowledge: false,
  },
  complete: {
    label: '完成',
    title: '标记 Campaign 已完成？',
    description: '仅内部登记为已完成，不会改动 Google Ads 侧；完成后不可再编辑，仅可归档。',
    danger: true,
    acknowledge: true,
  },
  archive: {
    label: '归档',
    title: '归档 Campaign？',
    description:
      '仅内部登记为归档状态，不会改动 Google Ads 侧；归档后保留历史归因记录，不可恢复，也不能再用于新建 Campaign。',
    danger: true,
    acknowledge: true,
  },
};

const CAMPAIGN_ACTION_META_EN: Record<CampaignAction, CampaignActionMeta> = {
  pause: {
    label: 'Pause',
    title: 'Pause Campaign?',
    description:
      'Records the pause internally only; Google Ads delivery is not changed (the launch runner or a person handles external delivery).',
    danger: false,
    acknowledge: false,
  },
  resume: {
    label: 'Resume',
    title: 'Resume Campaign?',
    description: 'Records the active state internally only; Google Ads is not changed.',
    danger: false,
    acknowledge: false,
  },
  complete: {
    label: 'Complete',
    title: 'Mark Campaign completed?',
    description:
      'Records completion internally only; Google Ads is not changed. After completion the Campaign cannot be edited, only archived.',
    danger: true,
    acknowledge: true,
  },
  archive: {
    label: 'Archive',
    title: 'Archive Campaign?',
    description:
      'Records archiving internally only; Google Ads is not changed. Attribution history is kept; this is irreversible and the Campaign can no longer be used for new launches.',
    danger: true,
    acknowledge: true,
  },
};

/** 当前语言的状态动作按钮/确认文案（zh 默认；en 见 EN 表）。 */
export function campaignActionMeta(action: CampaignAction): CampaignActionMeta {
  return getCurrentLocale() === 'zh-CN'
    ? CAMPAIGN_ACTION_META[action]
    : CAMPAIGN_ACTION_META_EN[action];
}

/** 详情页头部可用的状态动作（按当前状态 + campaigns:manage）。 */
export function availableCampaignActions(status: string): CampaignAction[] {
  const actions: CampaignAction[] = [];
  if (status === 'ACTIVE') actions.push('pause');
  if (status === 'PAUSED') actions.push('resume');
  if (status === 'ACTIVE' || status === 'PAUSED') actions.push('complete');
  if (status !== 'ARCHIVED') actions.push('archive');
  return actions;
}

/** Campaign 状态操作 → 目标状态（用于错误提示/说明）。 */
export const CAMPAIGN_ACTION_TARGET: Record<CampaignAction, string> = {
  pause: 'PAUSED',
  resume: 'ACTIVE',
  complete: 'COMPLETED',
  archive: 'ARCHIVED',
};
