import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

type ErrorStateProps = Omit<ComponentProps<'div'>, 'title'> & {
  title: string;
  description?: string;
  /** 주면 「다시 시도」 버튼을 보인다 */
  onRetry?: () => void;
  retryLabel?: string;
};

/** 불러오기 실패. 스크린 리더가 바로 읽도록 role="alert" */
export function ErrorState({ title, description, onRetry, retryLabel = '다시 시도', className, ...props }: ErrorStateProps) {
  return (
    <div role="alert" className={cn('flex flex-col items-center justify-center gap-2 py-16 text-center', className)} {...props}>
      <p className="text-lg font-bold leading-7 text-red-800 dark:text-red-300">{title}</p>
      {description && <p className="text-base leading-6 text-stone-500">{description}</p>}
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="mt-2 rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          {retryLabel}
        </button>
      )}
    </div>
  );
}
