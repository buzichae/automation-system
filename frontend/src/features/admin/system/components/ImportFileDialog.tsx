import { useEffect, useRef, useState, type FormEvent } from 'react';
import { cn } from '@/lib/utils';

type ImportFileDialogProps = {
  open: boolean;
  onClose: () => void;
  /** 고른 파일을 넘긴다. 미리보기는 바깥에서 한다 */
  onPick: (file: File) => void;
};

const smallButton = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/**
 * 데이터 가져오기 - 파일선택 팝업 (시안 11/22). [추가]를 누르면 파일을 넘기고 닫힌다.
 * 받을 수 있는 파일은 JSON뿐이다(시안 문구의 .zip은 API가 받지 않아 뺐다).
 */
export function ImportFileDialog({ open, onClose, onPick }: ImportFileDialogProps) {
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
      aria-labelledby="import-file-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-brand-dark-card text-black dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {open && <PickForm onClose={onClose} onPick={onPick} />}
    </dialog>
  );
}

function PickForm({ onClose, onPick }: Omit<ImportFileDialogProps, 'open'>) {
  const [file, setFile] = useState<File | null>(null);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (file) onPick(file);
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col px-[34px] pb-[30px] pt-[27px]">
      <h2 id="import-file-title" className="text-lg font-bold leading-7">
        데이터 가져오기 - 파일선택
      </h2>
      <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">가져올 백업 파일(.json)을 선택하세요.</p>
      <div className="mt-[22px] flex flex-col gap-1">
        <label htmlFor="import-file" className="text-xs font-semibold leading-5 text-zinc-600 dark:text-greyscale-400">
          백업 파일
        </label>
        <input
          id="import-file"
          type="file"
          accept="application/json,.json"
          onChange={(e) => setFile(e.target.files?.[0] ?? null)}
          className="w-full rounded-sm px-1 py-1 text-xs font-medium leading-5 outline outline-1 -outline-offset-1 outline-gray-400 file:mr-2 file:rounded-sm file:border-0 file:bg-gray-200 dark:file:bg-greyscale-700 file:px-2 file:py-0.5 file:text-xs file:text-zinc-900 dark:file:text-greyscale-50 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
        />
      </div>
      <div className="mt-[22px] flex justify-end gap-2">
        <button type="button" onClick={onClose} className={cn(smallButton, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600')}>
          취소
        </button>
        <button type="submit" disabled={!file} className={cn(smallButton, 'bg-orange-600 text-white')}>
          추가
        </button>
      </div>
    </form>
  );
}
