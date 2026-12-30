import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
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

/**
 * 服务端分页条（设计 §6.3；小舍 P2 补跳页）：
 * `共 N 条 · 第 x–y 条`；每页 20/50/100；上一页/下一页；页码跳转（输入 1 起的页码，越界夹取，非数字忽略）。
 */
export function Pagination({
  page,
  size,
  total,
  totalPages,
  onPageChange,
  onSizeChange,
}: PaginationProps) {
  const [jump, setJump] = useState('');
  const from = total === 0 ? 0 : page * size + 1;
  const to = Math.min(total, (page + 1) * size);
  const hasPrev = page > 0;
  const hasNext = page + 1 < totalPages;

  const goToPage = () => {
    const parsed = Number(jump.trim());
    if (jump.trim() === '' || !Number.isFinite(parsed)) return;
    const target = Math.min(totalPages, Math.max(1, Math.trunc(parsed)));
    setJump('');
    if (target - 1 !== page) onPageChange(target - 1);
  };

  return (
    <div className="flex flex-wrap items-center justify-between gap-3 text-sm text-muted-foreground">
      <span>
        共 {total} 条 · 第 {from}–{to} 条
      </span>
      <div className="flex flex-wrap items-center gap-2">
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
        {totalPages > 1 ? (
          <span className="flex items-center gap-1">
            <Input
              aria-label="跳至页码"
              className="h-8 w-16"
              inputMode="numeric"
              placeholder="页码"
              value={jump}
              onChange={(event) => setJump(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault();
                  goToPage();
                }
              }}
            />
            <span className="text-xs">/ {totalPages} 页</span>
            <Button variant="outline" size="sm" onClick={goToPage}>
              跳转
            </Button>
          </span>
        ) : null}
      </div>
    </div>
  );
}
