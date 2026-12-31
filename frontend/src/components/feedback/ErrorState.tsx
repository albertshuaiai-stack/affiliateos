import { Button } from '@/components/ui/button';
import { useI18n } from '@/i18n/I18nProvider';

interface ErrorStateProps {
  message: string;
  /** 稳定错误码（可选；仅收进「技术详情」折叠区，不放在主文案里） */
  code?: string;
  onRetry?: () => void;
}

/** 错误态（设计 §4.3 / §7.5：主文案给用户看；错误码/细节折叠，不显示堆栈）。 */
export function ErrorState({ message, code, onRetry }: ErrorStateProps) {
  const { t } = useI18n();
  return (
    <div className="flex justify-center py-10">
      <div
        role="alert"
        className="w-full max-w-md rounded-lg border border-destructive/30 bg-card p-6 text-center"
      >
        <p className="text-base font-semibold">{t('error.title')}</p>
        <p className="mt-2 text-sm text-muted-foreground">{message}</p>
        {code ? (
          <details className="mt-3 text-left text-xs text-muted-foreground">
            <summary className="cursor-pointer text-center">{t('error.techDetails')}</summary>
            <p className="mt-1 font-mono break-all">{t('error.code', { code })}</p>
          </details>
        ) : null}
        {onRetry ? (
          <Button className="mt-4" variant="outline" onClick={onRetry}>
            {t('common.retry')}
          </Button>
        ) : null}
      </div>
    </div>
  );
}
