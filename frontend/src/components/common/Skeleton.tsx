import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

/** 불러오는 동안 자리를 잡는 회색 막대 */
export function Skeleton({ className, ...props }: ComponentProps<'div'>) {
  return <div aria-hidden="true" className={cn('animate-pulse rounded-sm bg-stone-200 dark:bg-greyscale-700', className)} {...props} />;
}
