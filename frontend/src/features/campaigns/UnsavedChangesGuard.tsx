import { useEffect, type MutableRefObject } from 'react';
import { useBlocker } from 'react-router';
import { ConfirmDialog } from '@/components/ui/confirm-dialog';
import { useI18n } from '@/i18n/I18nProvider';

/**
 * 未保存变更提醒（组件规范 §7.4；小舍 P2）：
 * - 路由内跳转（含切 Tab / 返回 / 侧栏）→ useBlocker 拦截 + 确认对话框（放弃并离开 / 继续编辑）；
 * - 刷新/关闭标签页 → beforeunload 提醒；
 * - 仅表单 isDirty 为真时生效；
 * - `allowRef`：调用方在「成功提交后的主动跳转」前把 ref 置 true（ref 同步生效，不受 setState 批处理影响），避免拦截成功后的导航。
 */
export function UnsavedChangesGuard({
  when,
  allowRef,
}: {
  when: boolean;
  allowRef?: MutableRefObject<boolean>;
}) {
  const { t } = useI18n();
  const allowed = () => allowRef?.current === true;
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      when &&
      !allowed() &&
      (currentLocation.pathname !== nextLocation.pathname ||
        currentLocation.search !== nextLocation.search),
  );

  useEffect(() => {
    if (!when) return;
    const handler = (event: BeforeUnloadEvent) => {
      if (allowed()) return;
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', handler);
    return () => window.removeEventListener('beforeunload', handler);
  }, [when]);

  return (
    <ConfirmDialog
      open={blocker.state === 'blocked'}
      title={t('unsaved.title')}
      description={t('unsaved.desc')}
      confirmLabel={t('unsaved.discard')}
      cancelLabel={t('unsaved.keep')}
      danger
      acknowledge={false}
      onCancel={() => {
        blocker.reset?.();
      }}
      onConfirm={() => {
        blocker.proceed?.();
      }}
    />
  );
}
