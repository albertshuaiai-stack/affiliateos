import { Button } from '@/components/ui/button';

interface ErrorStateProps {
  message: string;
  onRetry?: () => void;
}

/** 错误态（不显示堆栈/内部细节；可重试按钮由调用方提供）。 */
export function ErrorState({ message, onRetry }: ErrorStateProps) {
  return (
    <div className="flex justify-center py-10">
      <div
        role="alert"
        className="w-full max-w-md rounded-lg border border-destructive/30 bg-card p-6 text-center"
      >
        <p className="text-base font-semibold">出错了</p>
        <p className="mt-2 text-sm text-muted-foreground">{message}</p>
        {onRetry ? (
          <Button className="mt-4" variant="outline" onClick={onRetry}>
            重试
          </Button>
        ) : null}
      </div>
    </div>
  );
}
