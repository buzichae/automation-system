import { useEffect, useRef, useState, type FormEvent } from 'react';
import { ApiError } from '@/lib/api/errors';
import { DATE_INPUT_MAX, isValidDate } from '@/lib/date';
import { cn } from '@/lib/utils';
import type { HolidayCreated } from '../api';
import { useCreateHoliday, useHolidayImpact } from '../hooks';

type HolidayAddDialogProps = {
  open: boolean;
  onDone: (created: HolidayCreated) => void;
  onClose: () => void;
};

const label = 'text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400';
const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600';
const button = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/** 회사 휴무일 추가 팝업 (시안 기준). 날짜를 고르면 다시 계산될 미완료 마감 수를 미리 보여 주고, 이미 쉬는 날이면 막는다 */
export function HolidayAddDialog({ open, onDone, onClose }: HolidayAddDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="holiday-add-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-brand-dark-card text-black dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {open && <AddForm onDone={onDone} onClose={onClose} />}
    </dialog>
  );
}

function AddForm({ onDone, onClose }: Omit<HolidayAddDialogProps, 'open'>) {
  const create = useCreateHoliday();
  const [date, setDate] = useState('');
  const [name, setName] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);
  const dateValid = isValidDate(date);
  // 틀린 날짜로는 영향 건수를 묻지 않는다
  const impact = useHolidayImpact(dateValid ? date : null);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (!date || !name.trim()) return setLocalError('날짜와 이름을 입력해 주세요.');
    if (!dateValid) return setLocalError('날짜를 바르게 입력해 주세요. 연도는 4자리예요.');
    if (impact.data?.holiday) return setLocalError('이미 쉬는 날이에요. 다른 날짜를 골라 주세요.');
    create.mutate({ date, name: name.trim() }, { onSuccess: onDone });
  }

  const error = localError ?? (create.error ? (create.error instanceof ApiError ? create.error.message : '추가하지 못했어요. 잠시 뒤 다시 시도해 주세요.') : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col px-[34px] pb-[17px] pt-[27px]">
      <h2 id="holiday-add-title" className="text-lg font-bold leading-7">
        회사 휴무일 추가
      </h2>
      <div className="mt-[22px] flex w-96 max-w-full flex-col gap-1">
        <label htmlFor="holiday-date" className={label}>
          날짜
        </label>
        <input id="holiday-date" type="date" max={DATE_INPUT_MAX} value={date} onChange={(e) => setDate(e.target.value)} className={field} />
      </div>
      {dateValid && impact.data && (
        <p className="mt-1 text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">
          {impact.data.holiday ? '이미 쉬는 날이에요. 다른 날짜를 골라 주세요.' : `추가하면 미완료 마감 ${impact.data.affectedTasks}건이 다시 계산돼요.`}
        </p>
      )}
      <div className="mt-2 flex w-96 max-w-full flex-col gap-1">
        <label htmlFor="holiday-name" className={label}>
          이름
        </label>
        <input id="holiday-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={100} className={field} />
      </div>
      {error && (
        <p role="alert" className="mt-2 text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      <div className="mt-[18px] mr-0.5 flex justify-end gap-[9px]">
        <button type="button" onClick={onClose} className={cn(button, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600')}>
          취소
        </button>
        <button type="submit" disabled={create.isPending} className={cn(button, 'bg-orange-600 text-white')}>
          추가
        </button>
      </div>
    </form>
  );
}
