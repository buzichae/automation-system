import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useIssueApiClient, type ApiClientScope } from '@/features/admin/api-clients';
import { useBusinesses } from '@/features/admin/master';
import { ApiError } from '@/lib/api/errors';
import { cn } from '@/lib/utils';

type TokenIssueDialogProps = {
  open: boolean;
  onClose: () => void;
};

const smallLabel = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-stone-400';
const smallField =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-stone-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600';
const smallButton = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

/**
 * 서비스 토큰 발급 팝업 (시안 없음 — 다른 관리자 팝업 모양).
 * 토큰 원문은 발급 응답에만 있어 이 팝업에서 한 번만 보여 주고, 닫으면 지운다(캐시에도 남기지 않음).
 */
export function TokenIssueDialog({ open, onClose }: TokenIssueDialogProps) {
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
      aria-labelledby="token-issue-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-zinc-900 text-black dark:text-stone-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {open && <IssueForm onClose={onClose} />}
    </dialog>
  );
}

function IssueForm({ onClose }: { onClose: () => void }) {
  const issue = useIssueApiClient();
  const businesses = useBusinesses();
  const [name, setName] = useState('');
  const [scope, setScope] = useState<ApiClientScope>('READ');
  const [picked, setPicked] = useState<string[]>([]);
  const [localError, setLocalError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  const options = (businesses.data?.items ?? []).filter((b) => b.active).map((b) => b.name);
  const issued = issue.data;

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (!name.trim()) return setLocalError('토큰 이름을 입력해 주세요.');
    issue.mutate({ name: name.trim(), scope, businesses: picked });
  }

  async function copy(token: string) {
    try {
      await navigator.clipboard.writeText(token);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  if (issued) {
    return (
      <div className="flex flex-col gap-3 px-[34px] pb-[30px] pt-[27px]">
        <h2 id="token-issue-title" className="text-lg font-bold leading-7">
          토큰을 발급했어요
        </h2>
        <p role="alert" className="text-xs font-medium leading-5 text-red-800 dark:text-red-300">
          토큰 원문은 지금 한 번만 보여요. 닫기 전에 복사해서 연동할 시스템에 넣어 주세요.
        </p>
        <div className="flex flex-col gap-1">
          <span className={smallLabel}>{issued.name}</span>
          <code className="break-all rounded-sm bg-gray-200 dark:bg-zinc-800 px-2 py-1.5 text-xs">{issued.token}</code>
        </div>
        <div className="mt-2 flex justify-end gap-2">
          <button type="button" onClick={() => void copy(issued.token)} className={cn(smallButton, 'bg-zinc-600 text-white')}>
            {copied ? '복사했어요' : '복사'}
          </button>
          <button type="button" onClick={onClose} className={cn(smallButton, 'bg-orange-600 text-white')}>
            닫기
          </button>
        </div>
      </div>
    );
  }

  const error = localError ?? (issue.error ? (issue.error instanceof ApiError ? issue.error.message : '발급하지 못했어요. 잠시 뒤 다시 시도해 주세요.') : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-2.5 px-[34px] pb-[30px] pt-[27px]">
      <h2 id="token-issue-title" className="text-lg font-bold leading-7">
        토큰 발급
      </h2>
      <div className="flex flex-col gap-1">
        <label htmlFor="token-name" className={smallLabel}>
          이름 (어느 시스템이 쓰는지)
        </label>
        <input id="token-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={100} className={smallField} />
      </div>
      <div className="flex flex-col gap-1">
        <label htmlFor="token-scope" className={smallLabel}>
          권한
        </label>
        <select id="token-scope" value={scope} onChange={(e) => setScope(e.target.value as ApiClientScope)} className={cn(smallField, 'cursor-pointer')}>
          <option value="READ">읽기</option>
          <option value="WRITE">쓰기</option>
        </select>
      </div>
      <fieldset className="flex flex-col gap-1">
        <legend className={smallLabel}>허용 사업 (고르지 않으면 모든 사업)</legend>
        <div className="flex flex-wrap gap-x-4 gap-y-1">
          {options.map((b) => (
            <label key={b} className="inline-flex items-center gap-1 text-xs font-medium cursor-pointer">
              <input
                type="checkbox"
                checked={picked.includes(b)}
                onChange={(e) => setPicked((prev) => (e.target.checked ? [...prev, b] : prev.filter((x) => x !== b)))}
                className="accent-orange-600"
              />
              {b}
            </label>
          ))}
        </div>
      </fieldset>
      {error && (
        <p role="alert" className="text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      <div className="mt-2.5 flex justify-end gap-2">
        <button type="button" onClick={onClose} className={cn(smallButton, 'bg-slate-50 dark:bg-zinc-800 text-zinc-900 dark:text-stone-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-zinc-600')}>
          취소
        </button>
        <button type="submit" disabled={issue.isPending} className={cn(smallButton, 'bg-orange-600 text-white')}>
          발급
        </button>
      </div>
    </form>
  );
}
