import type { ReactNode } from 'react';

interface EmptyStateProps {
  /** 一句主文案（如「还没有 Campaign」） */
  title: string;
  description?: string;
  /** 主操作（CTA）；由调用方按权限传入（只读成员不传） */
  action?: ReactNode;
}

/** 空态共享组件（设计 §4.3 / 小舍组件规范 v0.1：图标 + 一句话 + 主操作按钮）。 */
export function EmptyState({ title, description, action }: EmptyStateProps) {
  return (
    <div className="flex flex-col items-center gap-2 py-2 text-muted-foreground">
      <svg
        aria-hidden="true"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
        className="h-8 w-8 opacity-40"
      >
        <path d="M4 13.5 6.5 6h11L20 13.5V18a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4.5Z" />
        <path d="M4 13.5h4l1.5 2.5h5L16 13.5h4" />
      </svg>
      <p className="text-sm text-foreground">{title}</p>
      {description ? (
        <p className="max-w-md text-center text-xs text-muted-foreground">{description}</p>
      ) : null}
      {action ? <div className="mt-1">{action}</div> : null}
    </div>
  );
}
