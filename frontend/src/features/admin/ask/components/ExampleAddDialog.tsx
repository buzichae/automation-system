import { useEffect, useRef, useState, type FormEvent } from 'react';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import type { KnowledgeIntent } from '../api';
import { useSaveExample } from '../hooks';

type ExampleAddDialogProps = {
  /** null이면 닫힘 */
  intent: KnowledgeIntent | null;
  onStarted: (jobId: string, example: string) => void;
  onClose: () => void;
};

const button = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/** 의도에 예시 질문 하나를 추가하는 팝업 (시안 기준) */
export function ExampleAddDialog({ intent, onStarted, onClose }: ExampleAddDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (intent && !dialog.open) dialog.showModal();
    if (!intent && dialog.open) dialog.close();
  }, [intent]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="example-add-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-brand-dark-card text-black dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {intent && <AddForm key={intent.intent_key} intent={intent} onStarted={onStarted} onClose={onClose} />}
    </dialog>
  );
}

function AddForm({ intent, onStarted, onClose }: { intent: KnowledgeIntent } & Omit<ExampleAddDialogProps, 'intent'>) {
  const save = useSaveExample();
  const [example, setExample] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const text = example.trim();
    if (!text) return setLocalError('예시 질문을 입력해 주세요.');
    setLocalError(null);
    save.mutate({ intent_key: intent.intent_key, example: text }, { onSuccess: (res) => onStarted(res.job_id, text) });
  }

  const error = localError ?? (save.error ? (nlpErrorText(save.error) ?? (save.error instanceof ApiError ? save.error.message : '추가하지 못했어요. 잠시 뒤 다시 시도해 주세요.')) : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col px-[34px] pb-[29px] pt-[27px]">
      <h2 id="example-add-title" className="text-lg font-bold leading-7">
        예시 추가, {intent.name}
      </h2>
      <div className="mt-[22px] flex w-96 max-w-full flex-col gap-1">
        <label htmlFor="example-text" className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">
          예시 질문
        </label>
        <input
          id="example-text"
          value={example}
          onChange={(e) => setExample(e.target.value)}
          maxLength={4000}
          className="h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600"
        />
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
        <button type="submit" disabled={save.isPending} className={cn(button, 'bg-orange-600 text-white')}>
          추가
        </button>
      </div>
    </form>
  );
}
