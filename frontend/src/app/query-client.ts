import { QueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/problem';

/**
 * 查询重试策略：只对网络错误（status 0）与 5xx 重试 1 次；
 * 4xx（含 401/403/404/409）不自动重试（403 不触发刷新/不重放；由用户操作或失效重取处理）。
 */
export function shouldRetryQuery(failureCount: number, error: unknown): boolean {
  if (failureCount >= 1) return false;
  if (error instanceof ApiError) {
    return error.status === 0 || error.status >= 500;
  }
  return true;
}

/**
 * TanStack Query 默认值（设计 §4.3 / §7.4 / Q10）：
 * - GET 可重试 1 次（仅网络/5xx）；写请求不自动重试（避免重复创建/重复动作）；
 * - 不做全站定时轮询，默认窗口聚焦不自动 refetch（手动刷新）；
 * - 缓存仅在内存（不持久化），切换 workspace 时按 ['ws', id] 前缀清除（F1）。
 */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        gcTime: 5 * 60_000,
        retry: shouldRetryQuery,
        refetchOnWindowFocus: false,
        refetchOnReconnect: false,
      },
      mutations: {
        retry: false,
      },
    },
  });
}
