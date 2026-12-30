import { Loader2 } from 'lucide-react';

/** 加载态（局部/页面级；role=status 供读屏播报）。 */
export function LoadingState({ label = '加载中…' }: { label?: string }) {
  return (
    <div
      role="status"
      aria-live="polite"
      className="flex items-center justify-center gap-2 py-10 text-sm text-muted-foreground"
    >
      <Loader2 className="size-4 animate-spin" aria-hidden="true" />
      <span>{label}</span>
    </div>
  );
}
