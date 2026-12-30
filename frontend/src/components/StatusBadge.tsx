import { Badge, type BadgeVariant } from '@/components/ui/badge';
import { statusBadgeText } from '@/lib/statusLabels';

const STATUS_VARIANTS: Record<string, BadgeVariant> = {
  DRAFT: 'info',
  ACTIVE: 'success',
  PAUSED: 'warning',
  COMPLETED: 'secondary',
  ARCHIVED: 'secondary',
  CONFIGURED: 'success',
  OK: 'success',
  EXPIRED: 'warning',
  ENDED: 'secondary',
  DISABLED: 'secondary',
  NOT_CONFIGURED: 'secondary',
  NEVER_SYNCED: 'secondary',
  SYNCING: 'info',
  FAILED: 'danger',
  REVOKED: 'secondary',
  QUEUED: 'info',
  CLAIMED: 'info',
  EXECUTING: 'info',
  SUCCEEDED: 'success',
  DEAD: 'danger',
  CANCELLED: 'secondary',
};

/**
 * 统一状态徽标（设计 §6.5 / 小舍 P1-2）：不单靠颜色，显示「中文标签（英文原值）」，title 保留原值。
 * 未知状态退回原值。
 */
export function StatusBadge({ status }: { status: string }) {
  return (
    <Badge variant={STATUS_VARIANTS[status] ?? 'outline'} title={status}>
      {statusBadgeText(status)}
    </Badge>
  );
}
