import { cva, type VariantProps } from 'class-variance-authority';
import type { ComponentProps } from 'react';
import { StatusBadge } from '@/components/common/StatusBadge';
import { cn } from '@/lib/utils';
import type { TaskStatus } from '@/types/api';

const countVariants = cva('text-3xl font-bold leading-9', {
  variants: {
    tone: {
      danger: 'text-red-500',
      warning: 'text-amber-700',
      info: 'text-blue-700',
      neutral: 'text-zinc-900 dark:text-stone-50',
    },
  },
});

type SummaryCardProps = Omit<ComponentProps<'section'>, 'children'> &
  Required<Pick<VariantProps<typeof countVariants>, 'tone'>> & {
    label: string;
    /** 불러오는 중이면 undefined */
    count: number | undefined;
    unit: string;
    badgeStatus: TaskStatus;
    badgeLabel: string;
  };

/** 담당자 홈 맨 위의 요약 카드 한 장 (건수 + 상태 알약) */
export function SummaryCard({ label, count, unit, badgeStatus, badgeLabel, tone, className, ...props }: SummaryCardProps) {
  return (
    <section
      className={cn('rounded-xl bg-white dark:bg-zinc-800 px-6 py-4 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] flex flex-col gap-2.5', className)}
      {...props}
    >
      <div className="flex items-center justify-between gap-2">
        <h2 className="text-lg font-bold leading-7 text-zinc-600 dark:text-stone-300">{label}</h2>
        <StatusBadge status={badgeStatus} label={badgeLabel} />
      </div>
      <p className={cn('flex items-end justify-end', countVariants({ tone }))}>
        <span>{count ?? '-'}</span>
        <span className="text-lg leading-7">{unit}</span>
      </p>
    </section>
  );
}
