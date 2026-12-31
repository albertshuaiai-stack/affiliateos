import { useEffect } from 'react';
import { APP_NAME, type MessageKey } from './index';
import { useI18n } from './I18nProvider';

/**
 * 页面标题（设计 §6.6：document.title 随语言更新）。
 * 用法：`useDocumentTitle('auth.login.title')`；不传 key = 仅应用名。
 */
export function useDocumentTitle(key: MessageKey | null): void {
  const { t } = useI18n();
  useEffect(() => {
    document.title = key ? `${t(key)} · ${APP_NAME}` : APP_NAME;
  }, [t, key]);
}
