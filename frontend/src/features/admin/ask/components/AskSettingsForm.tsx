import { useState, type FormEvent } from 'react';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import type { AskSettings, AskSettingsPatch } from '../api';
import { useUpdateAskSettings } from '../hooks';

/** 바꿀 수 있는 기준값 (API 문서 07 표에 설명이 있는 것만). 후보 판정 기준값은 설명이 없어 빼 두었다 */
const FIELDS = [
  { key: 'answer_threshold', label: '분류 확정 점수', integer: false },
  { key: 'no_answer_threshold', label: '답 없음 기준 점수 (이보다 낮으면 답 없음)', integer: false },
  { key: 'minimum_margin', label: '1·2등 분류 점수 차이 최소값', integer: false },
  { key: 'qa_min_score', label: 'Q&A 최소 점수', integer: false },
  { key: 'qa_min_margin', label: 'Q&A 1·2등 점수 차이 최소값', integer: false },
  { key: 'document_min_score', label: '문서 구절 최소 점수', integer: false },
  { key: 'chunk_tokens', label: '문서 구절 자르기 단위 (토큰)', integer: true },
  { key: 'chunk_overlap', label: '문서 구절 겹침 (토큰)', integer: true },
] as const;

type FieldKey = (typeof FIELDS)[number]['key'];

type AskSettingsFormProps = {
  settings: AskSettings;
  /** 변경 요청이 받아들여지면 반영 작업 id를 넘긴다 */
  onStarted: (jobId: string) => void;
  className?: string;
};

const field =
  'h-8 w-full rounded-sm bg-transparent px-2 text-xs font-medium leading-5 text-neutral-700 dark:text-greyscale-200 outline outline-1 -outline-offset-1 outline-gray-400 focus-visible:outline-2 focus-visible:outline-orange-600';

/**
 * 물어보기 기준값 변경 (시안 없음 — 팝업 입력 칸 모양). 바뀐 값만 보낸다.
 * 반영이 끝나 지식을 다시 불러오면 바깥에서 key를 바꿔 새 값으로 다시 그린다.
 */
export function AskSettingsForm({ settings, onStarted, className }: AskSettingsFormProps) {
  const update = useUpdateAskSettings();
  const [values, setValues] = useState<Record<FieldKey, string>>(
    () => Object.fromEntries(FIELDS.map((f) => [f.key, String(settings[f.key])])) as Record<FieldKey, string>,
  );
  const [localError, setLocalError] = useState<string | null>(null);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLocalError(null);
    const patch: AskSettingsPatch = {};
    for (const f of FIELDS) {
      const raw = values[f.key].trim();
      const value = Number(raw);
      if (raw === '' || !Number.isFinite(value) || value < 0 || (f.integer && !Number.isInteger(value))) {
        return setLocalError(`${f.label}: ${f.integer ? '0 이상의 정수' : '0 이상의 숫자'}를 입력해 주세요.`);
      }
      if (value !== settings[f.key]) patch[f.key] = value;
    }
    if (Object.keys(patch).length === 0) return setLocalError('바뀐 값이 없어요.');
    update.mutate(patch, { onSuccess: (res) => onStarted(res.job_id) });
  }

  const error = localError ?? (update.error ? (nlpErrorText(update.error) ?? (update.error instanceof ApiError ? update.error.message : '저장하지 못했어요. 잠시 뒤 다시 시도해 주세요.')) : null);

  return (
    <form onSubmit={handleSubmit} noValidate className={cn('flex flex-col', className)}>
      <div className="grid grid-cols-1 gap-x-6 gap-y-3 md:grid-cols-2">
        {FIELDS.map((f) => (
          <div key={f.key} className="flex flex-col gap-1">
            <label htmlFor={`ask-setting-${f.key}`} className="text-xs font-semibold leading-5 text-zinc-600 dark:text-greyscale-400">
              {f.label}
            </label>
            <input
              id={`ask-setting-${f.key}`}
              type="number"
              inputMode="decimal"
              min={0}
              step={f.integer ? 1 : 0.001}
              value={values[f.key]}
              onChange={(e) => setValues((prev) => ({ ...prev, [f.key]: e.target.value }))}
              className={field}
            />
          </div>
        ))}
      </div>
      {error && (
        <p role="alert" className="mt-2 text-xs font-medium text-red-800 dark:text-red-300">
          {error}
        </p>
      )}
      <div className="mt-4 flex justify-end">
        <button
          type="submit"
          disabled={update.isPending}
          className="rounded-lg bg-orange-600 px-3 py-1 text-lg font-bold leading-7 text-white cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
        >
          저장
        </button>
      </div>
    </form>
  );
}
