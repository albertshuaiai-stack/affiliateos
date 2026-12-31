import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { useI18n } from '@/i18n/I18nProvider';

interface ConfirmDialogProps {
  open: boolean;
  title: string;
  description?: string;
  confirmLabel?: string;
  cancelLabel?: string;
  /** 危险操作（归档/删除/吊销等）使用 danger 按钮（设计 §6.3） */
  danger?: boolean;
  /**
   * 高影响确认（组件规范 §7.2）：归档/完成/吊销/轮换 token/删除凭证/移除成员等 ——
   * 额外显示「我已了解后果」勾选（默认不勾），未勾选时确认按钮禁用。
   */
  acknowledge?: boolean;
  /** 提交中：禁用按钮、不可关闭 */
  pending?: boolean;
  /** 提交失败时的错误信息（保留对话框并展示，不吞错误） */
  error?: string | null;
  onConfirm: () => void;
  onCancel: () => void;
}

/**
 * 统一确认对话框（设计 §6.3 / 组件规范 §7.2）：列出后果 + 确认/取消；
 * 基于 Dialog（焦点陷阱/初始焦点/关闭恢复/滚动锁/ESC/遮罩；提交中禁用关闭），失败由调用方保留并展示错误。
 */
export function ConfirmDialog({
  open,
  title,
  description,
  confirmLabel,
  cancelLabel,
  danger = true,
  acknowledge = true,
  pending = false,
  error = null,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const { t } = useI18n();
  const [acknowledged, setAcknowledged] = useState(false);

  // 每次重新打开都重置勾选
  useEffect(() => {
    if (open) setAcknowledged(false);
  }, [open]);

  const confirmDisabled = pending || (acknowledge && !acknowledged);

  return (
    <Dialog
      open={open}
      onClose={() => {
        if (!pending) onCancel();
      }}
      labelledBy="confirm-dialog-title"
      describedBy={description ? 'confirm-dialog-description' : undefined}
      pending={pending}
    >
      <h2 id="confirm-dialog-title" className="text-base font-semibold">
        {title}
      </h2>
      {description ? (
        <p
          id="confirm-dialog-description"
          className="mt-2 text-sm leading-6 whitespace-pre-line text-muted-foreground"
        >
          {description}
        </p>
      ) : null}
      {error ? (
        <p
          role="alert"
          className="mt-3 rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive"
        >
          {error}
        </p>
      ) : null}
      {acknowledge ? (
        <label className="mt-4 flex items-start gap-2 text-sm">
          <input
            type="checkbox"
            className="mt-0.5 h-4 w-4"
            checked={acknowledged}
            disabled={pending}
            onChange={(event) => setAcknowledged(event.target.checked)}
          />
          <span>{t('confirm.ack')}</span>
        </label>
      ) : null}
      <div className="mt-5 flex justify-end gap-2">
        <Button variant="outline" onClick={onCancel} disabled={pending}>
          {cancelLabel ?? t('confirm.cancel')}
        </Button>
        <Button
          variant={danger ? 'destructive' : 'default'}
          loading={pending}
          disabled={confirmDisabled}
          onClick={onConfirm}
        >
          {confirmLabel ?? t('confirm.confirm')}
        </Button>
      </div>
    </Dialog>
  );
}
