import { cva, type VariantProps } from 'class-variance-authority';
import type { ComponentProps } from 'react';
import { TASK_STATUS_LABEL } from '@/lib/task-status';
import { cn } from '@/lib/utils';
import type { TaskStatus } from '@/types/api';

const statusBadgeVariants = cva(
  'inline-flex items-center justify-center rounded-[32px] px-3 py-1 text-sm font-medium leading-5 whitespace-nowrap',
  {
    variants: {
      /** OVERDUE·DUE_SOON·AWAITING_REVIEW·ALWAYS는 시안 색. 나머지는 시안이 없어 임시 색 */
      status: {
        OVERDUE: 'bg-rose-300/80 text-red-800',
        DUE_SOON: 'bg-amber-100/80 text-amber-800',
        DUE_WEEK: 'bg-yellow-100/80 text-yellow-800',
        PLANNED: 'bg-stone-200/80 text-zinc-700',
        AWAITING_REVIEW: 'bg-blue-200/80 text-blue-800',
        DONE: 'bg-green-100/80 text-green-800',
        ALWAYS: 'bg-gray-200/80 text-zinc-900',
      },
    },
  },
);

type StatusBadgeProps = Omit<ComponentProps<'span'>, 'children'> &
  Required<Pick<VariantProps<typeof statusBadgeVariants>, 'status'>> & {
    /** 기본 문구 대신 쓸 문구 (요약 카드의 「즉시 처리」 등) */
    label?: string;
  };

/** 할 일 상태 알약. 색만으로 뜻을 전하지 않도록 항상 글자를 함께 보인다 */
export function StatusBadge({ status, label, className, ...props }: StatusBadgeProps) {
  return (
    <span className={cn(statusBadgeVariants({ status }), className)} {...props}>
      {label ?? TASK_STATUS_LABEL[status as TaskStatus]}
    </span>
  );
}
