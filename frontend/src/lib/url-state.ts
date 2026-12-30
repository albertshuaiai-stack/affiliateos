import { useCallback } from 'react';
import { useSearchParams } from 'react-router';

export const PAGE_SIZES = [20, 50, 100] as const;

/** 列表页分页参数（从 URL query 读取；非法值回退 page=0 / size=20）。 */
export function readPageParams(params: URLSearchParams): { page: number; size: number } {
  const rawPage = Number(params.get('page') ?? '0');
  const page = Number.isInteger(rawPage) && rawPage >= 0 ? rawPage : 0;
  const rawSize = Number(params.get('size') ?? '20');
  const size = (PAGE_SIZES as readonly number[]).includes(rawSize) ? rawSize : 20;
  return { page, size };
}

/**
 * 列表页 URL 状态（设计 §4.1/§5.1：筛选/分页/Tab 入 URL query，便于分享、刷新、前进后退）。
 * 值为 null/'' 的键会被删除；使用 replace 避免每次筛选都产生历史记录。
 */
export function useUrlQuery() {
  const [params, setParams] = useSearchParams();
  const setQuery = useCallback(
    (patch: Record<string, string | null>) => {
      setParams(
        (previous) => {
          const next = new URLSearchParams(previous);
          Object.entries(patch).forEach(([key, value]) => {
            if (value === null || value === '') next.delete(key);
            else next.set(key, value);
          });
          return next;
        },
        { replace: true },
      );
    },
    [setParams],
  );
  return { params, setQuery };
}
