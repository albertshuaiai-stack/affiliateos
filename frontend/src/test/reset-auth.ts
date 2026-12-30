import { cleanup } from '@testing-library/react';
import { clearSession, consumeSessionEnd } from '@/api/session';

/**
 * 测试清理：先卸载组件（停掉订阅与请求），再复位会话内存/本地存储。
 * 注意：先 cleanup 再 clearSession，避免会话通知触发已挂载组件在 act 之外更新。
 */
export function resetAuthState(): void {
  cleanup();
  clearSession('logout');
  consumeSessionEnd();
  try {
    localStorage.clear();
    sessionStorage.clear();
  } catch {
    // ignore
  }
}
