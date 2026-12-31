import { Badge, type BadgeVariant } from '@/components/ui/badge';
import { useI18n } from '@/i18n/I18nProvider';
import { statusLabel } from '@/lib/statusLabels';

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
 * 统一状态徽标：不单靠颜色；显示当前语言标签（i18n v1.4），title 保留原值（英文枚举）。
 * 未知状态退回原值。
 */
export function StatusBadge({ status }: { status: string }) {
  const { locale } = useI18n();
  return (
    <Badge variant={STATUS_VARIANTS[status] ?? 'outline'} title={status}>
      {statusLabel(status, locale)}
    </Badge>
  );
}
