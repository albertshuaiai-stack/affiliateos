/**
 * 分页适配器（F0 骨架；设计 §7.1 / P1-3 / G11）。
 * 后端分页形状不统一，UI 组件只消费统一的 Page<T> 视图模型：
 * - Spring Data：{ content, page, size, totalElements, totalPages }（4.1/4.2 成员等）
 * - 4.4 Campaign 等：{ items, page, size, total, hasMore? }
 * - 4.6.3 keyset：[{ items, nextCursor, hasMore }]
 */
export interface Page<T> {
  items: T[];
  page?: number;
  size?: number;
  total?: number;
  hasMore?: boolean;
  nextCursor?: string | null;
}

export interface SpringPagedResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ItemsPageResponse<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
  hasMore?: boolean;
}

export interface KeysetResponse<T> {
  items: T[];
  nextCursor?: string | null;
  hasMore: boolean;
}

export function fromSpringPage<T>(raw: SpringPagedResponse<T>): Page<T> {
  const hasMore = raw.page + 1 < raw.totalPages;
  return {
    items: raw.content,
    page: raw.page,
    size: raw.size,
    total: raw.totalElements,
    hasMore,
  };
}

export function fromItemsPage<T>(raw: ItemsPageResponse<T>): Page<T> {
  const hasMore = raw.hasMore ?? raw.page * raw.size + raw.items.length < raw.total;
  return {
    items: raw.items,
    page: raw.page,
    size: raw.size,
    total: raw.total,
    hasMore,
  };
}

export function fromKeyset<T>(raw: KeysetResponse<T>): Page<T> {
  return {
    items: raw.items,
    hasMore: raw.hasMore,
    nextCursor: raw.nextCursor ?? null,
  };
}
