import { describe, expect, it } from 'vitest';
import { fromItemsPage, fromKeyset, fromSpringPage } from './adapters';

describe('pagination adapters', () => {
  it('Spring 分页 {content,page,size,totalElements,totalPages} → Page<T>', () => {
    const page = fromSpringPage({
      content: ['a', 'b'],
      page: 0,
      size: 2,
      totalElements: 5,
      totalPages: 3,
    });
    expect(page).toEqual({ items: ['a', 'b'], page: 0, size: 2, total: 5, hasMore: true });
    const last = fromSpringPage({
      content: ['e'],
      page: 2,
      size: 2,
      totalElements: 5,
      totalPages: 3,
    });
    expect(last.hasMore).toBe(false);
  });

  it('4.4 {items,page,size,total} → Page<T>，hasMore 按总数推算', () => {
    const first = fromItemsPage({ items: [1, 2], page: 0, size: 2, total: 5 });
    expect(first).toEqual({ items: [1, 2], page: 0, size: 2, total: 5, hasMore: true });
    const last = fromItemsPage({ items: [5], page: 2, size: 2, total: 5 });
    expect(last.hasMore).toBe(false);
    const explicit = fromItemsPage({ items: [1], page: 0, size: 1, total: 99, hasMore: false });
    expect(explicit.hasMore).toBe(false);
  });

  it('keyset {items,nextCursor,hasMore} → Page<T>', () => {
    const page = fromKeyset({ items: [{ id: 'k1' }], nextCursor: 'cursor-2', hasMore: true });
    expect(page).toEqual({ items: [{ id: 'k1' }], hasMore: true, nextCursor: 'cursor-2' });
    const end = fromKeyset({ items: [], nextCursor: null, hasMore: false });
    expect(end.nextCursor).toBeNull();
    expect(end.hasMore).toBe(false);
  });
});
