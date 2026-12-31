import { useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { useI18n } from '@/i18n/I18nProvider';

export interface SecretRevealDialogProps {
  title: string;
  /** 上下文说明（如账号名 / 操作结果） */
  description?: string;
  /** 值的名称（如 "token"） */
  secretLabel?: string;
  secret: string;
  /** 追加说明（如用途） */
  warning?: string;
  onClose: () => void;
}

/**
 * 一次性 secret 展示（组件规范 §7.3 / 设计 §6.3）：
 * - 值只读、可选中、等宽字体；提供「复制」（失败 → 自动选中 + 提示按 Ctrl+C），不自动复制；
 * - 固定警告「仅显示一次，关闭后不可再查看；请立即保存到安全位置」；
 * - 只能通过「我已保存（关闭）」关闭（ESC/遮罩不关闭，防误关丢 token）；初始焦点在「复制」；
 * - 不写 localStorage/sessionStorage/日志/URL；关闭即清空内存状态（由调用方卸载本组件）。
 */
export function SecretRevealDialog({
  title,
  description,
  secretLabel = 'token',
  secret,
  warning,
  onClose,
}: SecretRevealDialogProps) {
  const { t } = useI18n();
  const [copied, setCopied] = useState(false);
  const [copyFailed, setCopyFailed] = useState(false);
  const codeRef = useRef<HTMLElement>(null);

  const copy = async () => {
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(secret);
        setCopied(true);
        setCopyFailed(false);
        return;
      }
      throw new Error('clipboard unavailable');
    } catch {
      setCopied(false);
      setCopyFailed(true);
      // 降级：自动选中文本，提示手动复制
      const node = codeRef.current;
      if (node && typeof window.getSelection === 'function') {
        const range = document.createRange();
        range.selectNodeContents(node);
        const selection = window.getSelection();
        selection?.removeAllRanges();
        selection?.addRange(range);
      }
    }
  };

  return (
    <Dialog
      open
      onClose={onClose}
      labelledBy="secret-reveal-title"
      describedBy="secret-reveal-description"
      closeOnEsc={false}
      closeOnOverlay={false}
      initialFocusRef={codeRef}
      className="max-w-lg"
    >
      <div aria-live="polite" className="sr-only">
        {t('secret.shownOnce', { label: secretLabel })}
      </div>
      <h2 id="secret-reveal-title" className="text-base font-semibold">
        {title}
      </h2>
      {description ? (
        <p id="secret-reveal-description" className="mt-1 text-sm text-muted-foreground">
          {description}
        </p>
      ) : null}
      <p className="mt-2 rounded-md border border-warning/40 bg-warning/10 px-3 py-2 text-sm text-warning-foreground">
        {t('secret.warning')}
      </p>
      <div className="mt-3 flex items-center gap-2">
        <code
          ref={codeRef}
          tabIndex={-1}
          className="flex-1 rounded border bg-muted px-2 py-1 font-mono text-xs break-all select-all"
        >
          {secret}
        </code>
        <Button size="sm" variant="outline" onClick={() => void copy()}>
          {copied ? t('secret.copied') : t('secret.copy')}
        </Button>
      </div>
      {copyFailed ? (
        <p role="status" className="mt-2 text-xs text-muted-foreground">
          {t('secret.manual')}
        </p>
      ) : null}
      {warning ? <p className="mt-3 text-xs text-muted-foreground">{warning}</p> : null}
      <div className="mt-4 flex justify-end">
        <Button onClick={onClose}>{t('secret.savedClose')}</Button>
      </div>
    </Dialog>
  );
}
