import { useEffect, useRef, type ReactNode } from 'react';

type ActionDialogProps = {
  open: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
};

/** 네이티브 <dialog> 기반 대화상자. 포커스 가두기·Esc 닫기는 브라우저가 맡는다. */
export function ActionDialog({ open, title, onClose, children }: ActionDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);

  return (
    <dialog ref={ref} onClose={onClose} aria-label={title}
            className="m-auto w-full max-w-md rounded-lg p-0 bg-white text-zinc-900 dark:bg-zinc-900 dark:text-stone-50 backdrop:bg-black/40">
      {open && (
        <div className="p-6 flex flex-col gap-4">
          <h2 className="text-lg font-bold">{title}</h2>
          {children}
        </div>
      )}
    </dialog>
  );
}
