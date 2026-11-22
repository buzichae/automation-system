import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { useBusinesses } from '@/features/admin/master';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import type { IntentTargetType, Knowledge } from '../api';
import { useSaveIntent } from '../hooks';

/** NLP의 사업 값: 빈 문자열이면 공통(모든 사업) */
const COMMON = '';
const MAX_NAME = 300;

const TARGET_TYPES: { value: IntentTargetType; label: string }[] = [
  { value: 'QA', label: '등록 답변 (Q&A)' },
  { value: 'DOC', label: '문서' },
  { value: 'SCREEN', label: '화면 안내' },
];

type IntentAddDialogProps = {
  /** null이면 닫힘. 연결 대상 목록(Q&A·문서·화면)을 여기서 고른다 */
  knowledge: Knowledge | null;
  /** 등록 요청이 받아들여지면 반영 작업 id를 넘긴다 */
  onStarted: (jobId: string, name: string) => void;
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

/** 의도(API 이름 intent, 명세의 「분류」) 등록 팝업 (시안 없음 — 문서 등록 팝업 모양). 이름 · 사업(공통 또는 하나) · 연결 종류 · 연결 대상 */
export function IntentAddDialog({ knowledge, onStarted, onClose }: IntentAddDialogProps) {
  const ref = useRef<HTMLDialogElement>(null);
  const open = knowledge !== null;

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);

  return (
    <dialog
      ref={ref}
      aria-labelledby="intent-add-title"
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      className="m-auto w-[489px] max-w-[calc(100vw-2rem)] rounded-lg bg-slate-50 dark:bg-brand-dark-card text-black dark:text-greyscale-50 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] backdrop:bg-black/20"
    >
      {knowledge && <AddForm knowledge={knowledge} onStarted={onStarted} onClose={onClose} />}
    </dialog>
  );
}

function AddForm({ knowledge, onStarted, onClose }: { knowledge: Knowledge } & Omit<IntentAddDialogProps, 'knowledge'>) {
  const businesses = useBusinesses();
  const save = useSaveIntent();
  const [name, setName] = useState('');
  const [business, setBusiness] = useState(COMMON);
  const [targetType, setTargetType] = useState<IntentTargetType>('QA');
  const [target, setTarget] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  const businessOptions = (businesses.data?.items ?? []).filter((b) => b.active).map((b) => b.name);
  const targetOptions =
    targetType === 'QA'
      ? knowledge.qa.filter((q) => q.active).map((q) => ({ value: q.qa_key, label: `${q.qa_key} · ${q.question}` }))
      : targetType === 'DOC'
        ? knowledge.documents.filter((d) => d.active).map((d) => ({ value: d.id, label: d.title }))
        : Object.keys(knowledge.settings.screen_routes ?? {}).map((key) => ({ value: key, label: key }));

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    const trimmed = name.trim();
    if (!trimmed) return setLocalError('의도 이름을 입력해 주세요.');
    if (!target) return setLocalError('연결 대상을 골라 주세요.');
    save.mutate(
      { name: trimmed, business, target_type: targetType, target, ...(targetType === 'QA' ? { qa_keys: [target] } : {}) },
      { onSuccess: (res) => onStarted(res.job_id, trimmed) },
    );
  }

  const error = localError ?? (save.error ? (nlpErrorText(save.error) ?? (save.error instanceof ApiError ? save.error.message : '등록하지 못했어요. 잠시 뒤 다시 시도해 주세요.')) : null);

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col px-[34px] pb-[29px] pt-[27px]">
      <h2 id="intent-add-title" className="text-lg font-bold leading-7">
        의도 등록
      </h2>
      <div className="mt-[22px] flex w-96 max-w-full flex-col gap-3">
        <Field id="intent-name" title="의도 이름">
          <input id="intent-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={MAX_NAME} className={field} />
        </Field>
        <Field id="intent-business" title="사업">
          <select id="intent-business" value={business} onChange={(e) => setBusiness(e.target.value)} className={cn(field, 'cursor-pointer')}>
            <option value={COMMON}>공통 (모든 사업)</option>
            {businessOptions.map((b) => (
              <option key={b} value={b}>
                {b}
              </option>
            ))}
          </select>
        </Field>
        <Field id="intent-target-type" title="연결 종류">
          <select
            id="intent-target-type"
            value={targetType}
            onChange={(e) => {
              setTargetType(e.target.value as IntentTargetType);
              setTarget('');
            }}
            className={cn(field, 'cursor-pointer')}
          >
            {TARGET_TYPES.map((t) => (
              <option key={t.value} value={t.value}>
                {t.label}
              </option>
            ))}
          </select>
        </Field>
        <Field id="intent-target" title="연결 대상">
          <select id="intent-target" value={target} onChange={(e) => setTarget(e.target.value)} className={cn(field, 'cursor-pointer')}>
            <option value="">{targetOptions.length === 0 ? '고를 수 있는 대상이 없어요' : '대상 선택'}</option>
            {targetOptions.map((t) => (
              <option key={t.value} value={t.value}>
                {t.label}
              </option>
            ))}
          </select>
        </Field>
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
          등록
        </button>
      </div>
    </form>
  );
}
