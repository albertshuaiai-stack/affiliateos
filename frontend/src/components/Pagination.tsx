import { Button } from '@/components/ui/button';
import { Select } from '@/components/ui/select';
import { PAGE_SIZES } from '@/lib/url-state';

interface PaginationProps {
  page: number;
  size: number;
  total: number;
  totalPages: number;
  onPageChange: (page: number) => void;
  onSizeChange: (size: number) => void;
}

/** 服务端分页条（设计 §6.3：`共 N 条 · 第 x-y 条`；上一页/下一页；每页 20/50/100）。 */
export function Pagination({
  page,
  size,
  total,
  totalPages,
  onPageChange,
  onSizeChange,
}: PaginationProps) {
  const from = total === 0 ? 0 : page * size + 1;
  const to = Math.min(total, (page + 1) * size);
  const hasPrev = page > 0;
  const hasNext = page + 1 < totalPages;

  return (
    <div className="flex flex-wrap items-center justify-between gap-3 text-sm text-muted-foreground">
      <span>
        共 {total} 条 · 第 {from}–{to} 条
      </span>
      <div className="flex items-center gap-2">
        <label className="flex items-center gap-2">
          <span className="text-xs">每页</span>
          <Select
            aria-label="每页条数"
            className="h-8 w-auto"
            value={String(size)}
            onChange={(event) => onSizeChange(Number(event.target.value))}
          >
            {PAGE_SIZES.map((option) => (
              <option key={option} value={option}>
                {option} 条
              </option>
            ))}
          </Select>
        </label>
        <Button
          variant="outline"
          size="sm"
          disabled={!hasPrev}
          onClick={() => onPageChange(page - 1)}
        >
          上一页
        </Button>
        <Button
          variant="outline"
          size="sm"
          disabled={!hasNext}
          onClick={() => onPageChange(page + 1)}
        >
          下一页
        </Button>
      </div>
    </div>
  );
}
