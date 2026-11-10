import { useId, useState, type FormEvent } from 'react';
import type { User } from '@/types/api';
import { ActionDialog } from './ActionDialog';

type RejectDialogProps = {
  user: User | null;
  pending: boolean;
  error: string | null;
  onSubmit: (reason: string) => void;
  onClose: () => void;
};

/** 가입 거절: 사유는 감사 로그에 남는다(선택). */
export function RejectDialog({ user, pending, error, onSubmit, onClose }: RejectDialogProps) {
  return (
    <ActionDialog open={user !== null} title={user ? `가입 거절 · ${user.email}` : '가입 거절'} onClose={onClose}>
      {user && <RejectForm key={user.id} pending={pending} error={error} onSubmit={onSubmit} onClose={onClose} />}
    </ActionDialog>
  );
}

function RejectForm({ pending, error, onSubmit, onClose }: Omit<RejectDialogProps, 'user'>) {
  const reasonId = useId();
  const errId = useId();
  const [reason, setReason] = useState('');

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    onSubmit(reason.trim());
  }

  return (
    <form onSubmit={handleSubmit} className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <label htmlFor={reasonId} className="text-xs font-medium text-stone-500 dark:text-stone-400">거절 사유 (선택, 500자까지)</label>
        <input id={reasonId} value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} aria-describedby={errId}
               className="h-9 rounded-lg border border-stone-300 bg-white px-2 text-sm text-zinc-900 focus-visible:outline-2 focus-visible:outline-orange-600" />
      </div>
      <p id={errId} role="alert" className="min-h-4 text-xs font-medium text-rose-400 dark:text-red-400">{error}</p>
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onClose}
                className="h-9 px-4 rounded-lg text-xs font-semibold bg-zinc-100 text-zinc-900 dark:bg-neutral-800 dark:text-stone-50">
          취소
        </button>
        <button type="submit" disabled={pending} aria-busy={pending || undefined}
                className="h-9 px-4 rounded-lg text-xs font-semibold bg-rose-500 text-stone-50 disabled:cursor-wait">
          거절
        </button>
      </div>
    </form>
  );
}
