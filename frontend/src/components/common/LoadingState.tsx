import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';
import { Skeleton } from './Skeleton';

type LoadingStateProps = ComponentProps<'div'> & {
  rows?: number;
  /** 스크린 리더용 안내 문구 */
  label: string;
};

/** 목록·표가 불러와지는 동안 */
export function LoadingState({ rows = 5, label, className, ...props }: LoadingStateProps) {
  return (
    <div role="status" className={cn('flex flex-col gap-3', className)} {...props}>
      <span className="sr-only">{label}</span>
      {Array.from({ length: rows }, (_, i) => (
        <Skeleton key={i} className="h-16 w-full" />
      ))}
    </div>
  );
}
