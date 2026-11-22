import { useEffect, useRef } from 'react';
import type { Course } from '@/types/api';

type DeleteCourseDialogProps = {
  course: Course | null;
  pending: boolean;
  onConfirm: () => void;
  onClose: () => void;
};

const button = 'rounded-lg px-3 py-1 text-lg font-bold leading-7 cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/**
 * 과정 삭제 확인 (시안 없음 — 버튼 색은 목록 시안을 따른다).
 * 처리 기록이 있으면 서버가 보관하고, 없으면 실제로 지워 되돌릴 수 없다.
 */
export function DeleteCourseDialog({ course, pending, onConfirm, onClose }: DeleteCourseDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (course && !dialog.open) dialog.showModal();
    if (!course && dialog.open) dialog.close();
  }, [course]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="delete-course-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[420px] max-w-[calc(100vw-2rem)] rounded-xl bg-white dark:bg-brand-dark-card p-6 text-zinc-900 dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/30"
    >
      {course && (
        <div className="flex flex-col gap-4">
          <h2 id="delete-course-title" className="text-lg font-bold leading-7">
            {course.externalKey} 과정을 삭제할까요?
          </h2>
          <p className="text-base leading-6 text-zinc-600 dark:text-greyscale-300">
            처리 기록이 있는 과정은 보관되고 「보관됨」에서 복원할 수 있어요. 처리 기록이 없으면 완전히 지워져 되돌릴 수 없어요.
          </p>
          <div className="flex justify-end gap-2">
            <button type="button" onClick={onClose} className={`${button} bg-zinc-100 dark:bg-greyscale-800 outline outline-1 -outline-offset-1 outline-neutral-400`}>
              취소
            </button>
            <button type="button" disabled={pending} onClick={onConfirm} className={`${button} bg-red-400 text-white`}>
              삭제
            </button>
          </div>
        </div>
      )}
    </dialog>
  );
}
