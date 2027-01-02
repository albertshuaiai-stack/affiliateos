import { cn } from '@/lib/utils';
import { getCurrentLocale, tFor } from '@/i18n';

/**
 * 页面级骨架屏（组件规范 §4；小舍 P2）：首屏 / 列表 / 详情首次加载用骨架（aria-hidden 占位），
 * 容器 `role="status" aria-busy="true"` + 视觉隐藏文案；替代整页 spinner（`LoadingState` 仅用于行内/按钮旁）。
 */
export function PageSkeleton({
  label,
  rows = 4,
  className,
}: {
  label?: string;
  rows?: number;
  className?: string;
}) {
  const text = label ?? tFor(getCurrentLocale(), 'common.loadingDots');
  return (
    <div role="status" aria-busy="true" className={cn('space-y-3', className)}>
      <span className="sr-only">{text}</span>
      <div aria-hidden="true" className="space-y-3">
        <div className="h-8 w-1/3 animate-pulse rounded bg-muted" />
        <div className="h-20 w-full animate-pulse rounded bg-muted" />
        {Array.from({ length: rows }).map((_, index) => (
          <div key={index} className="h-10 w-full animate-pulse rounded bg-muted" />
        ))}
      </div>
    </div>
  );
}
