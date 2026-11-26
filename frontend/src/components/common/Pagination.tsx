import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

type PaginationProps = Omit<ComponentProps<'nav'>, 'onChange'> & {
  /** 1부터 */
  page: number;
  size: number;
  total: number;
  onChange: (page: number) => void;
  /** 스크린 리더용 이름 */
  label: string;
};

const button =
  'h-8 rounded-lg bg-white dark:bg-greyscale-800 px-3 text-sm font-semibold text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600 cursor-pointer disabled:cursor-not-allowed disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-orange-600';

/** 이전 · 현재/전체 · 다음. 한 쪽뿐이면 그리지 않는다 */
export function Pagination({ page, size, total, onChange, label, className, ...props }: PaginationProps) {
  const last = Math.max(1, Math.ceil(total / size));
  if (last <= 1) return null;
  return (
    <nav aria-label={label} className={cn('flex items-center justify-center gap-3 text-sm', className)} {...props}>
      <button type="button" disabled={page <= 1} onClick={() => onChange(page - 1)} className={button}>
        이전
      </button>
      <span aria-current="page" className="font-medium text-zinc-600 dark:text-greyscale-300">
        {page} / {last}
      </span>
      <button type="button" disabled={page >= last} onClick={() => onChange(page + 1)} className={button}>
        다음
      </button>
    </nav>
  );
}
