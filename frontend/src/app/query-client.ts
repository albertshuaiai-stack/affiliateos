import { QueryClient } from '@tanstack/react-query';

/**
 * TanStack Query 默认值（设计 §4.3 / §7.4 / Q10）：
 * - GET 可重试 1 次（幂等）；写请求不自动重试（避免重复创建/重复动作）；
 * - 不做全站定时轮询，默认窗口聚焦不自动 refetch（手动刷新）；
 * - 缓存仅在内存（不持久化），切换 workspace 时按 ['ws', id] 前缀清除（F1）。
 */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        gcTime: 5 * 60_000,
        retry: 1,
        refetchOnWindowFocus: false,
        refetchOnReconnect: false,
      },
      mutations: {
        retry: false,
      },
    },
  });
}
