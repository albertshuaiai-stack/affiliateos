import { useEffect, useState } from 'react';
import { Outlet, useLocation, useNavigate } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { consumeSessionEnd, restoreSession } from '@/api/session';
import { PageSkeleton } from '@/components/feedback/PageSkeleton';
import { clearSessionExpired, markSessionExpired } from '@/features/auth/session-expired';
import { useI18n } from '@/i18n/I18nProvider';
import { isPublicPath, sanitizeNextPath } from '@/lib/navigation';
import { useSession } from './useSession';

/**
 * 根布局：
 * - 启动时恢复会话（设计 v1.1 §3.4 规则 3：先借 access，再进锁刷新；恢复中显示加载态）；
 * - 会话结束（登出 / 刷新失败）全局处理：清 query 缓存 → 跳登录（过期带 next；登录页按提示标记显示“会话已过期”）。
 */
export function RootLayout() {
  const session = useSession();
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [restoring, setRestoring] = useState(true);
  const { t } = useI18n();

  useEffect(() => {
    let cancelled = false;
    restoreSession().finally(() => {
      if (!cancelled) setRestoring(false);
    });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    const reason = session.endReason;
    if (!reason) return;
    // 会话结束：清空内存查询缓存（不跨用户/跨会话复用）
    queryClient.clear();
    const publicPage = isPublicPath(location.pathname);
    if (reason === 'refresh-failed') {
      // 会话过期：置一次性提示标记；受保护页面 → /login?next=<当前路径+query>（全部标签页各自处理）
      markSessionExpired();
      if (!publicPage) {
        const next = sanitizeNextPath(location.pathname + location.search);
        const target = next !== '/' ? `/login?next=${encodeURIComponent(next)}` : '/login';
        navigate(target, { replace: true });
      }
    } else {
      // 用户登出：全部标签页回 /login（无 next；不弹过期提示）
      clearSessionExpired();
      if (!publicPage) {
        navigate('/login', { replace: true });
      }
    }
    consumeSessionEnd();
  }, [session.endReason, location.pathname, location.search, navigate, queryClient]);

  if (restoring) {
    return (
      <main className="flex min-h-screen items-center justify-center">
        <PageSkeleton label={t('common.restoringSession')} />
      </main>
    );
  }
  return <Outlet />;
}
