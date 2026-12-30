import { env } from '@/lib/env';

/**
 * 拼接 API URL（只允许站内相对路径）。
 * - 浏览器 / jsdom 测试（存在 window）：解析为**同源绝对 URL**（仍是同源请求；便于 fetch 与 MSW 拦截）；
 * - Node 单元测试（无 window）：保持 `${apiBase}${path}` 相对形式。
 * 绝对 URL（http://…、javascript: 等）直接拒绝，避免把请求 / token 发往外部。
 */
export function apiUrl(path: string): string {
  if (/^[a-z][a-z0-9+.-]*:/i.test(path)) {
    throw new Error('apiUrl: path must be site-relative (absolute URLs are not allowed)');
  }
  const normalized = path.startsWith('/') ? path : `/${path}`;
  const joined = `${env.apiBase}${normalized}`;
  if (env.apiBase.startsWith('/') && typeof window !== 'undefined') {
    return new URL(joined, window.location.origin).toString();
  }
  return joined;
}
