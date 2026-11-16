import { cn } from '@/lib/utils';

export type TaskScope = 'area' | 'all';

type ScopeToggleProps = {
  value: TaskScope;
  onChange: (value: TaskScope) => void;
  labels: Record<TaskScope, string>;
  /** 그룹 이름 (스크린 리더용) */
  groupLabel: string;
};

/** 시안의 「내 할 일 / 전체 할 일」 알약 전환 */
export function ScopeToggle({ value, onChange, labels, groupLabel }: ScopeToggleProps) {
  const options: TaskScope[] = ['area', 'all'];
  return (
    <div role="group" aria-label={groupLabel} className="inline-flex h-8 rounded-[32px] bg-zinc-100 dark:bg-zinc-800 p-0.5 outline outline-1 -outline-offset-1 outline-neutral-700">
      {options.map((option) => (
        <button
          key={option}
          type="button"
          aria-pressed={value === option}
          onClick={() => onChange(option)}
          className={cn(
            'rounded-[32px] px-7 text-sm font-medium leading-5 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600',
            value === option ? 'bg-zinc-600 text-slate-50' : 'text-zinc-900 dark:text-stone-50',
          )}
        >
          {labels[option]}
        </button>
      ))}
    </div>
  );
}
