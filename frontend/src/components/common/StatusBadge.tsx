import { cva, type VariantProps } from 'class-variance-authority';
import type { ComponentProps } from 'react';
import { TASK_STATUS_LABEL } from '@/lib/task-status';
import { cn } from '@/lib/utils';

const statusBadgeVariants = cva('inline-flex items-center justify-center rounded-[32px] font-medium whitespace-nowrap', {
  variants: {
    /**
     * 할 일 상태 + 확인 필요(`needsAttention`, 상태와 별개로 붙는 표시).
     * OVERDUE·DUE_SOON·AWAITING_REVIEW·ALWAYS는 시안 색. 나머지는 시안이 없어 임시 색.
     * NEEDS_ATTENTION은 같은 「확인 필요」 문구를 쓰는 리더 확인 대기(파랑 채움)와 구별되도록 테두리만 있는 모양
     */
    status: {
      OVERDUE: 'bg-rose-300/80 text-red-800',
      DUE_SOON: 'bg-amber-100/80 text-amber-800',
      DUE_WEEK: 'bg-yellow-100/80 text-yellow-800',
      PLANNED: 'bg-stone-200/80 text-zinc-700',
      AWAITING_REVIEW: 'bg-blue-200/80 text-blue-800',
      DONE: 'bg-green-100/80 text-green-800',
      ALWAYS: 'bg-gray-200/80 text-zinc-900',
      NEEDS_ATTENTION: 'border border-amber-600 text-amber-800 dark:border-amber-400 dark:text-amber-300',
    },
    size: {
      default: 'px-3 py-1 text-sm leading-5',
      /** 다른 배지 아래에 덧붙일 때 (시안 없음) */
      sm: 'px-2 py-px text-xs leading-4',
    },
  },
  defaultVariants: { size: 'default' },
});

type BadgeStatus = NonNullable<VariantProps<typeof statusBadgeVariants>['status']>;

const BADGE_LABEL: Record<BadgeStatus, string> = { ...TASK_STATUS_LABEL, NEEDS_ATTENTION: '확인 필요' };

type StatusBadgeProps = Omit<ComponentProps<'span'>, 'children'> &
  VariantProps<typeof statusBadgeVariants> & {
    status: BadgeStatus;
    /** 기본 문구 대신 쓸 문구 (요약 카드의 「즉시 처리」 등) */
    label?: string;
  };

/** 할 일 상태 알약. 색만으로 뜻을 전하지 않도록 항상 글자를 함께 보인다 */
export function StatusBadge({ status, size, label, className, ...props }: StatusBadgeProps) {
  return (
    <span className={cn(statusBadgeVariants({ status, size }), className)} {...props}>
      {label ?? BADGE_LABEL[status]}
    </span>
  );
}
