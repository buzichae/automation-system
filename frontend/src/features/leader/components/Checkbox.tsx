import { Check } from 'lucide-react';
import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

type CheckboxProps = Omit<ComponentProps<'input'>, 'type' | 'size'> & {
  /** 시안: 머리글(전체 선택) 16px, 줄 20px */
  size?: 'sm' | 'md';
};

/** 시안의 체크박스: 흰 칸 + 회색 테두리, 고르면 진한 체크 표시. 실제 입력은 기본 checkbox라 키보드·스크린 리더가 그대로 동작한다 */
export function Checkbox({ size = 'md', className, ...props }: CheckboxProps) {
  return (
    <span className={cn('relative inline-flex shrink-0', size === 'md' ? 'size-5' : 'size-4', className)}>
      <input
        type="checkbox"
        className="peer size-full appearance-none bg-white dark:bg-greyscale-800 outline outline-1 -outline-offset-1 outline-neutral-400 cursor-pointer disabled:cursor-not-allowed disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-orange-600"
        {...props}
      />
      <Check
        aria-hidden="true"
        strokeWidth={3}
        className="pointer-events-none absolute inset-0 m-auto hidden size-3.5 text-zinc-900 dark:text-greyscale-50 peer-checked:block"
      />
    </span>
  );
}
