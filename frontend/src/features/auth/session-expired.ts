const SESSION_EXPIRED_KEY = 'ao.session-expired';

/**
 * “会话已过期”一次性提示标记（按标签页存 sessionStorage，避免把状态塞进 URL 或被重渲染覆盖）。
 * 由 RootLayout 在 refresh 失败时置位；登录成功/用户登出时清除；登录页读取后展示提示。
 */
export function markSessionExpired(): void {
  try {
    sessionStorage.setItem(SESSION_EXPIRED_KEY, '1');
  } catch {
    // 存储不可用：仅影响提示展示
  }
}

export function clearSessionExpired(): void {
  try {
    sessionStorage.removeItem(SESSION_EXPIRED_KEY);
  } catch {
    // ignore
  }
}

export function hasSessionExpiredNotice(): boolean {
  try {
    return sessionStorage.getItem(SESSION_EXPIRED_KEY) === '1';
  } catch {
    return false;
  }
}
