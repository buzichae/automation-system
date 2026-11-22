import { cn } from '@/lib/utils';

export type TaskScope = 'area' | 'all';

type ScopeToggleProps = {
  value: TaskScope;
  onChange: (value: TaskScope) => void;
  labels: Record<TaskScope, string>;
  /** 그룹 이름 (스크린 리더용) */
  groupLabel: string;
};

/** 시안의 「내 할 일 / 전체 할 일」 알약 전환 (전체 w-56, 알약 두 개가 같은 너비) */
export function ScopeToggle({ value, onChange, labels, groupLabel }: ScopeToggleProps) {
  const options: TaskScope[] = ['area', 'all'];
  return (
    <div role="group" aria-label={groupLabel} className="inline-flex h-8 w-56 rounded-[32px] bg-zinc-100 dark:bg-greyscale-700 p-0.5 outline outline-1 -outline-offset-1 outline-neutral-700 dark:outline-greyscale-800">
      {options.map((option) => (
        <button
          key={option}
          type="button"
          aria-pressed={value === option}
          onClick={() => onChange(option)}
          className={cn(
            'flex-1 rounded-[32px] text-center text-sm font-medium leading-5 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600',
            value === option ? 'bg-zinc-600 text-slate-50 dark:bg-zinc-100 dark:text-brand-black' : 'text-zinc-900',
          )}
        >
          {labels[option]}
        </button>
      ))}
    </div>
  );
}
