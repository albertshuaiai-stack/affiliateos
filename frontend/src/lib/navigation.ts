/** 匿名可访问的页面（未登录/会话结束时不强制跳登录）。 */
export const PUBLIC_PATHS = ['/login', '/register', '/verify-email'] as const;

export function isPublicPath(pathname: string): boolean {
  return (PUBLIC_PATHS as readonly string[]).includes(pathname);
}

/**
 * 只接受**站内相对路径**作为登录后回跳目标（防开放重定向；token 永不进 URL 以外的敏感参数）。
 * 拒绝：非 `/` 开头、协议相对 `//`、反斜杠、控制字符、以及指向认证页的 next（避免登录循环）。
 */
export function sanitizeNextPath(raw: string | null | undefined, fallback = '/'): string {
  if (typeof raw !== 'string' || raw.length === 0 || raw.length > 2000) return fallback;
  if (!raw.startsWith('/')) return fallback;
  if (raw.startsWith('//') || raw.includes('\\')) return fallback;
  // 拒绝控制字符（CR/LF、NUL 等），避免 header/日志注入类构造
  for (let index = 0; index < raw.length; index += 1) {
    const code = raw.charCodeAt(index);
    if (code < 0x20 || code === 0x7f) return fallback;
  }
  const pathname = raw.split('?')[0].split('#')[0];
  if (isPublicPath(pathname)) return fallback;
  return raw;
}

/** 构造登录页地址：next 仅保留安全站内路径；根路径不附 next。 */
export function buildLoginPath(next?: string | null): string {
  const safe = sanitizeNextPath(next, '/');
  return safe === '/' ? '/login' : `/login?next=${encodeURIComponent(safe)}`;
}
