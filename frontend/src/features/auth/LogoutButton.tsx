import { useState } from 'react';
import { useI18n } from '@/i18n/useI18n';
import { useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { logoutCurrentBrowser } from '@/api/session';
import { Button } from '@/components/ui/button';

/** 退出登录：撤销当前浏览器全部标签页的会话（广播）；其它设备会话不撤销。 */
export function LogoutButton() {
  const { t } = useI18n();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [pending, setPending] = useState(false);

  async function handleLogout(): Promise<void> {
    setPending(true);
    try {
      await logoutCurrentBrowser();
      queryClient.clear();
      navigate('/login', { replace: true });
    } finally {
      setPending(false);
    }
  }

  return (
    <Button
      variant="ghost"
      size="sm"
      loading={pending}
      onClick={() => {
        void handleLogout();
      }}
    >
      {t('auth.logout')}
    </Button>
  );
}
