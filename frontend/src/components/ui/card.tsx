import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

// shadcn/ui Card（设计 §6.2：卡片圆角 8px、轻阴影）。
export function Card({ className, ...props }: ComponentProps<'div'>) {
  return (
    <div
      data-slot="card"
      className={cn('rounded-lg border bg-card text-card-foreground shadow-sm', className)}
      {...props}
    />
  );
}

export function CardHeader({ className, ...props }: ComponentProps<'div'>) {
  return (
    <div
      data-slot="card-header"
      className={cn('flex flex-col gap-1.5 p-6', className)}
      {...props}
    />
  );
}

export function CardTitle({ className, ...props }: ComponentProps<'div'>) {
  return (
    <div
      data-slot="card-title"
      className={cn('text-base leading-snug font-semibold', className)}
      {...props}
    />
  );
}

export function CardDescription({ className, ...props }: ComponentProps<'p'>) {
  return (
    <p
      data-slot="card-description"
      className={cn('text-sm text-muted-foreground', className)}
      {...props}
    />
  );
}

export function CardContent({ className, ...props }: ComponentProps<'div'>) {
  return <div data-slot="card-content" className={cn('p-6 pt-0', className)} {...props} />;
}

export function CardFooter({ className, ...props }: ComponentProps<'div'>) {
  return (
    <div
      data-slot="card-footer"
      className={cn('flex items-center p-6 pt-0', className)}
      {...props}
    />
  );
}

/** 详情页的只读字段网格（<dl>；每个子项放 <dt>/<dd>）。 */
export function CardGrid({ className, ...props }: ComponentProps<'dl'>) {
  return (
    <dl
      data-slot="card-grid"
      className={cn('grid gap-x-4 gap-y-3 text-sm sm:grid-cols-2 lg:grid-cols-3', className)}
      {...props}
    />
  );
}
