import { Badge, type BadgeVariant } from '@/components/ui/badge';

const STATUS_VARIANTS: Record<string, BadgeVariant> = {
  ACTIVE: 'success',
  CONFIGURED: 'success',
  OK: 'success',
  PAUSED: 'warning',
  EXPIRED: 'warning',
  ENDED: 'secondary',
  ARCHIVED: 'secondary',
  DISABLED: 'secondary',
  NOT_CONFIGURED: 'secondary',
  NEVER_SYNCED: 'secondary',
  SYNCING: 'info',
  FAILED: 'danger',
};

/** 状态徽标（不单靠颜色：同时显示原值文本；状态值保留后端枚举原样）。 */
export function StatusBadge({ status }: { status: string }) {
  return <Badge variant={STATUS_VARIANTS[status] ?? 'outline'}>{status}</Badge>;
}
