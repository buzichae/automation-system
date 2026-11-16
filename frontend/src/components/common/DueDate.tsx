import type { ComponentProps } from 'react';
import { weekdayLabel } from '@/lib/date';
import { cn } from '@/lib/utils';

type DueDateProps = Omit<ComponentProps<'div'>, 'children'> & {
  /** "2026-11-13". 상시 업무는 null */
  dueDate: string | null;
  rawDate?: string | null;
  /** 마감일을 당긴 사유 (토요일·일요일·공휴일 이름). 안 당겼으면 null */
  shiftReason?: string | null;
  /** 마감일이 없을 때 보일 문구 */
  emptyLabel?: string;
};

/** 마감일 + 요일. 당겼다면 아래 칩에 원래 날짜(취소선)와 사유를 보인다 (시안 기준) */
export function DueDate({ dueDate, rawDate, shiftReason, emptyLabel = '-', className, ...props }: DueDateProps) {
  if (dueDate === null) {
    return (
      <div className={cn('text-lg font-bold leading-7 text-zinc-900 dark:text-stone-50', className)} {...props}>
        {emptyLabel}
      </div>
    );
  }
  return (
    <div className={cn('inline-flex w-36 flex-col items-end gap-0.5', className)} {...props}>
      <div className="flex items-center gap-2 self-stretch text-lg font-bold leading-7 text-zinc-900 dark:text-stone-50">
        <span>{dueDate}</span>
        <span>({weekdayLabel(dueDate)})</span>
      </div>
      {shiftReason && (
        <div className="inline-flex items-center justify-center gap-[5px] rounded-sm bg-orange-100 dark:bg-orange-600/20 px-[5px] py-0.5 text-xs font-medium leading-4">
          {rawDate && (
            <del className="text-neutral-500 dark:text-stone-400">
              <span className="sr-only">원래 날짜 </span>
              {rawDate}
            </del>
          )}
          <span className="text-orange-600">{shiftReason}</span>
        </div>
      )}
    </div>
  );
}
