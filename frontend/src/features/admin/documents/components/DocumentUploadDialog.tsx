import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useBusinesses } from '@/features/admin/master';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import { useUploadDocument } from '../hooks';

/** NLP 한도(16MB). Spring 한도(20MB)보다 작아 이 값이 실제 한도다 */
const MAX_PDF_BYTES = 16 * 1024 * 1024;
const COMMON = '';

type DocumentUploadDialogProps = {
  open: boolean;
  /** 등록 요청이 받아들여지면 반영 작업 id를 넘긴다 */
  onStarted: (jobId: string, title: string) => void;
  onClose: () => void;
};

const label = 'text-xs font-semibold leading-5 text-zinc-600 dark:text-greyscale-400';
const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600';
const button = 'h-8 rounded-lg px-3 py-1 text-xs font-semibold leading-5 cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

function Field({ id, title, children }: { id: string; title: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className={label}>
        {title}
      </label>
      {children}
    </div>
  );
}

/** 문서 등록 팝업 (시안 없음 — 템플릿 수정 팝업 모양). 제목 · 사업(공통 또는 하나) · PDF */
export function DocumentUploadDialog({ open, onStarted, onClose }: DocumentUploadDialogProps) {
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
      aria-labelledby="doc-upload-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-brand-dark-card text-black dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {open && <UploadForm onStarted={onStarted} onClose={onClose} />}
    </dialog>
  );
}

function UploadForm({ onStarted, onClose }: Omit<DocumentUploadDialogProps, 'open'>) {
  const businesses = useBusinesses();
  const upload = useUploadDocument();
  const [title, setTitle] = useState('');
  const [business, setBusiness] = useState(COMMON);
  const [file, setFile] = useState<File | null>(null);
  const [localError, setLocalError] = useState<string | null>(null);

  const options = (businesses.data?.items ?? []).filter((b) => b.active).map((b) => b.name);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    if (!title.trim()) return setLocalError('제목을 입력해 주세요.');
    if (!file) return setLocalError('PDF 파일을 골라 주세요.');
    if (file.type !== 'application/pdf' && !file.name.toLowerCase().endsWith('.pdf')) return setLocalError('PDF 파일만 올릴 수 있어요.');
    if (file.size > MAX_PDF_BYTES) return setLocalError('파일이 너무 커요. 16MB 이하만 올릴 수 있어요.');
    const trimmed = title.trim();
    upload.mutate({ file, title: trimmed, business }, { onSuccess: (res) => onStarted(res.job_id, trimmed) });
  }

  const error = localError ?? (upload.error ? (nlpErrorText(upload.error) ?? (upload.error instanceof ApiError ? upload.error.message : '올리지 못했어요. 잠시 뒤 다시 시도해 주세요.')) : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-2.5 px-[34px] pb-[30px] pt-[27px]">
      <h2 id="doc-upload-title" className="text-lg font-bold leading-7">
        문서 등록
      </h2>
      <Field id="doc-title" title="제목">
        <input id="doc-title" value={title} onChange={(e) => setTitle(e.target.value)} maxLength={256} className={field} />
      </Field>
      <Field id="doc-business" title="사업">
        <select id="doc-business" value={business} onChange={(e) => setBusiness(e.target.value)} className={cn(field, 'cursor-pointer')}>
          <option value={COMMON}>공통 (모든 사업)</option>
          {options.map((b) => (
            <option key={b} value={b}>
              {b}
            </option>
          ))}
        </select>
      </Field>
      <Field id="doc-file" title="PDF 파일 (16MB 이하)">
        <input
          id="doc-file"
          type="file"
          accept="application/pdf,.pdf"
          onChange={(e) => setFile(e.target.files?.[0] ?? null)}
          className="text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 file:mr-2 file:rounded-sm file:border-0 file:bg-gray-200 file:px-2 file:py-1 file:text-xs focus-visible:outline-2 focus-visible:outline-orange-600"
        />
      </Field>

      {error && (
        <p role="alert" className="text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      <div className="mt-2.5 flex justify-end gap-2">
        <button type="button" onClick={onClose} className={cn(button, 'bg-slate-50 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-gray-300 dark:outline-greyscale-600')}>
          취소
        </button>
        <button type="submit" disabled={upload.isPending} className={cn(button, 'bg-orange-600 text-white')}>
          등록
        </button>
      </div>
    </form>
  );
}
