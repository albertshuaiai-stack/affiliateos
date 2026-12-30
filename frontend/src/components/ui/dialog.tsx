import { useEffect, useRef, type ReactNode, type RefObject } from 'react';
import { createPortal } from 'react-dom';
import { cn } from '@/lib/utils';

const FOCUSABLE_SELECTOR = [
  'a[href]',
  'button:not([disabled])',
  'textarea:not([disabled])',
  'input:not([disabled])',
  'select:not([disabled])',
  '[tabindex]:not([tabindex="-1"])',
].join(',');

export interface DialogProps {
  open: boolean;
  onClose: () => void;
  /** 标题元素 id（aria-labelledby；调用方渲染标题时带上同一 id） */
  labelledBy?: string;
  /** 描述元素 id（aria-describedby） */
  describedBy?: string;
  /** 打开时的初始焦点元素（缺省：面板内首个可操作控件；否则面板本身） */
  initialFocusRef?: RefObject<HTMLElement | null>;
  /** ESC 关闭（默认 true）；提交中由 pending 统一禁用 */
  closeOnEsc?: boolean;
  /** 点击遮罩关闭（默认 true）；提交中由 pending 统一禁用 */
  closeOnOverlay?: boolean;
  /** 提交中：不可关闭、aria-busy */
  pending?: boolean;
  className?: string;
  children: ReactNode;
}

/**
 * 弹窗基础组件（设计 v1.3 §6.3 / 小舍组件规范 §7.1）：
 * portal 到 body；role=dialog + aria-modal + labelledby/describedby；打开记录 activeElement → 焦点移入 →
 * Tab/Shift+Tab 焦点陷阱 → 关闭恢复焦点；背景滚动锁；ESC / 遮罩可配；pending 时不可关闭。
 * 所有弹窗（ConfirmDialog / SecretRevealDialog / 未来抽屉）必须基于本组件，禁止再手写 fixed inset-0。
 */
export function Dialog({
  open,
  onClose,
  labelledBy,
  describedBy,
  initialFocusRef,
  closeOnEsc = true,
  closeOnOverlay = true,
  pending = false,
  className,
  children,
}: DialogProps) {
  const panelRef = useRef<HTMLDivElement>(null);
  // 回调与选项走 ref，effect 只在 open 变化时执行（避免每次渲染重置焦点）
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;
  const pendingRef = useRef(pending);
  pendingRef.current = pending;
  const closeOnEscRef = useRef(closeOnEsc);
  closeOnEscRef.current = closeOnEsc;
  const initialFocusRefRef = useRef(initialFocusRef);
  initialFocusRefRef.current = initialFocusRef;

  useEffect(() => {
    if (!open) return;
    const panel = panelRef.current;
    if (!panel) return;
    const previous = document.activeElement instanceof HTMLElement ? document.activeElement : null;

    const focusables = (): HTMLElement[] =>
      Array.from(panel.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR)).filter(
        (el) => !el.hasAttribute('disabled') && el.getAttribute('aria-hidden') !== 'true',
      );

    const initial = initialFocusRefRef.current?.current ?? focusables()[0] ?? panel;
    initial.focus();

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        if (closeOnEscRef.current && !pendingRef.current) {
          event.stopPropagation();
          onCloseRef.current();
        }
        return;
      }
      if (event.key !== 'Tab') return;
      const list = focusables();
      if (list.length === 0) {
        event.preventDefault();
        panel.focus();
        return;
      }
      const first = list[0];
      const last = list[list.length - 1];
      const active = document.activeElement;
      const inside = active instanceof Node && panel.contains(active);
      if (event.shiftKey) {
        if (!inside || active === first) {
          event.preventDefault();
          last.focus();
        }
      } else if (!inside || active === last) {
        event.preventDefault();
        first.focus();
      }
    };

    document.addEventListener('keydown', onKeyDown, true);
    return () => {
      document.removeEventListener('keydown', onKeyDown, true);
      document.body.style.overflow = previousOverflow;
      if (previous && document.contains(previous)) previous.focus();
    };
  }, [open]);

  if (!open) return null;

  return createPortal(
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && closeOnOverlay && !pending) onClose();
      }}
    >
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        aria-busy={pending || undefined}
        tabIndex={-1}
        className={cn(
          'w-full max-w-md rounded-lg border bg-card p-6 shadow-lg outline-none',
          className,
        )}
      >
        {children}
      </div>
    </div>,
    document.body,
  );
}
