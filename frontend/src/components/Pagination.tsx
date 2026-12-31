import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Select } from '@/components/ui/select';
import { useI18n } from '@/i18n/I18nProvider';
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
 * 服务端分页条（设计 §6.3；小舍 P2 补跳页；i18n 双语）：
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
  const { t } = useI18n();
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
      <span>{t('pagination.summary', { total, from, to })}</span>
      <div className="flex flex-wrap items-center gap-2">
        <label className="flex items-center gap-2">
          <span className="text-xs">{t('pagination.perPage')}</span>
          <Select
            aria-label={t('pagination.perPageAria')}
            className="h-8 w-auto"
            value={String(size)}
            onChange={(event) => onSizeChange(Number(event.target.value))}
          >
            {PAGE_SIZES.map((option) => (
              <option key={option} value={option}>
                {t('pagination.option', { n: option })}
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
          {t('pagination.prev')}
        </Button>
        <Button
          variant="outline"
          size="sm"
          disabled={!hasNext}
          onClick={() => onPageChange(page + 1)}
        >
          {t('pagination.next')}
        </Button>
        {totalPages > 1 ? (
          <span className="flex items-center gap-1">
            <Input
              aria-label={t('pagination.jumpAria')}
              className="h-8 w-16"
              inputMode="numeric"
              placeholder={t('pagination.pagePlaceholder')}
              value={jump}
              onChange={(event) => setJump(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault();
                  goToPage();
                }
              }}
            />
            <span className="text-xs">{t('pagination.ofTotal', { n: totalPages })}</span>
            <Button variant="outline" size="sm" onClick={goToPage}>
              {t('pagination.jump')}
            </Button>
          </span>
        ) : null}
      </div>
    </div>
  );
}
