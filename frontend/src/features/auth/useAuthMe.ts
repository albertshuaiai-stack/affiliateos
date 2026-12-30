import { useQuery } from '@tanstack/react-query';
import { authApi } from '@/api/auth';
import { queryKeys } from '@/lib/queryKeys';

/** 当前用户资料（GET /auth/me；仅展示用，不是权限来源）。 */
export function useAuthMe() {
  return useQuery({
    queryKey: queryKeys.authMe(),
    queryFn: () => authApi.me(),
    staleTime: 5 * 60_000,
  });
}
