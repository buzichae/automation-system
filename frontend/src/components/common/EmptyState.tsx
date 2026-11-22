import type { ComponentProps, ReactNode } from 'react';
import { cn } from '@/lib/utils';

type EmptyStateProps = Omit<ComponentProps<'div'>, 'title'> & {
  title: string;
  description?: string;
  action?: ReactNode;
};

/** 결과가 없을 때. 문구는 화면이 정해서 넘긴다 */
export function EmptyState({ title, description, action, className, ...props }: EmptyStateProps) {
  return (
    <div className={cn('flex flex-col items-center justify-center gap-2 py-16 text-center', className)} {...props}>
      <p className="text-lg font-bold leading-7 text-zinc-900 dark:text-greyscale-50">{title}</p>
      {description && <p className="text-base leading-6 text-stone-500">{description}</p>}
      {action}
    </div>
  );
}
