import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

// shadcn/ui Label（设计 §6.3：label 在上、必填星号、错误在字段下）。
export function Label({ className, ...props }: ComponentProps<'label'>) {
  return (
    <label
      data-slot="label"
      className={cn(
        'flex items-center gap-2 text-sm leading-none font-medium select-none peer-disabled:cursor-not-allowed peer-disabled:opacity-50',
        className,
      )}
      {...props}
    />
  );
}
