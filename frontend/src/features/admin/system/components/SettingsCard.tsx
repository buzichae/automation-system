import { useState, type FormEvent } from 'react';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { JobStatusNotice, useKnowledge, useUpdateAskSettings } from '@/features/admin/ask';
import { ApiError, nlpErrorText } from '@/lib/api/errors';
import type { SettingsPatch, SystemSettings } from '../api';
import { useSettings, useUpdateSettings } from '../hooks';
import { card, cardButton, cardDesc, cardField, cardLabel, cardTitle } from '../styles';

function errorText(e: unknown) {
  return nlpErrorText(e) ?? (e instanceof ApiError ? e.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.');
}

/**
 * 설정 칸 (시안 11/22): 임박 기준 · 물어보기 확신 기준값 · 질문 기록 보관 일수.
 * - 확신 기준값은 물어보기 기준값의 「분류 확정 점수」(`answer_threshold`, PATCH /admin/ask-settings)다(사용자 결정 11/22).
 *   NLP가 반영을 마쳐야 적용되어 「반영 중」 안내를 보인다. 같은 값은 물어보기 관리 화면에서도 고칠 수 있다.
 * - 시안의 「후보 수」는 API v4에서 3개 고정이라 뺐다.
 * - 나머지 설정(허용 도메인·알림 발송 시각)은 4칸 아래 「추가 설정」에 있다.
 */
export function SettingsCard() {
  const settings = useSettings();
  const knowledge = useKnowledge();
  // 저장하면 값이 바뀌어 폼이 새로 그려지므로 안내·반영 작업은 여기 둔다
  const [message, setMessage] = useState<string | null>(null);
  const [jobId, setJobId] = useState<string | null>(null);

  return (
    <section aria-labelledby="settings-title" className={card}>
      <h2 id="settings-title" className={cardTitle}>
        설정
      </h2>
      {settings.isPending ? (
        <LoadingState label="설정을 불러오는 중" rows={3} />
      ) : settings.isError ? (
        <ErrorState title="설정을 불러오지 못했어요." onRetry={() => void settings.refetch()} />
      ) : (
        <SettingsForm
          key={`${JSON.stringify(settings.data)}-${String(knowledge.data?.settings.answer_threshold)}`}
          settings={settings.data}
          threshold={knowledge.data?.settings.answer_threshold ?? null}
          thresholdState={knowledge.isPending ? 'loading' : knowledge.isError ? 'error' : 'ready'}
          message={message}
          setMessage={setMessage}
          onJob={setJobId}
        />
      )}
      <JobStatusNotice jobId={jobId} pendingText="확신 기준값을 물어보기에 반영하는 중이에요." doneText="확신 기준값을 반영했어요." className="mt-2 text-xs" />
    </section>
  );
}

type SettingsFormProps = {
  settings: SystemSettings;
  /** 지금 분류 확정 점수. 물어보기 지식을 못 불러왔으면 null */
  threshold: number | null;
  thresholdState: 'loading' | 'error' | 'ready';
  message: string | null;
  setMessage: (message: string | null) => void;
  onJob: (jobId: string) => void;
};

function SettingsForm({ settings, threshold, thresholdState, message, setMessage, onJob }: SettingsFormProps) {
  const update = useUpdateSettings();
  const updateAsk = useUpdateAskSettings();
  const [soonDays, setSoonDays] = useState(String(settings.dueSoonBusinessDays));
  const [confidence, setConfidence] = useState(threshold == null ? '' : String(threshold));
  const [retention, setRetention] = useState(settings.questionLogRetentionDays == null ? '' : String(settings.questionLogRetentionDays));
  const [localError, setLocalError] = useState<string | null>(null);
  const pending = update.isPending || updateAsk.isPending;
  const serverError = update.error ?? updateAsk.error;

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setMessage(null);
    setLocalError(null);
    const soon = Number(soonDays);
    if (!Number.isInteger(soon) || soon < 1) return setLocalError('임박 기준은 1 이상의 정수로 입력해 주세요.');
    const keep = retention.trim() === '' ? null : Number(retention);
    if (keep !== null && (!Number.isInteger(keep) || keep < 1)) return setLocalError('보관 일수는 1 이상의 정수로 입력하거나 비워 두세요.');
    const nextConfidence = threshold == null ? null : Number(confidence);
    if (nextConfidence !== null && (confidence.trim() === '' || Number.isNaN(nextConfidence) || nextConfidence < 0 || nextConfidence > 1)) {
      return setLocalError('확신 기준값은 0에서 1 사이 숫자로 입력해 주세요.');
    }

    // 바뀐 필드만 보낸다
    const patch: SettingsPatch = {};
    if (soon !== settings.dueSoonBusinessDays) patch.dueSoonBusinessDays = soon;
    if (keep !== settings.questionLogRetentionDays) patch.questionLogRetentionDays = keep;
    const askChanged = nextConfidence !== null && nextConfidence !== threshold;
    if (Object.keys(patch).length === 0 && !askChanged) return setMessage('바뀐 내용이 없어요.');

    if (Object.keys(patch).length > 0) update.mutate(patch, { onSuccess: () => setMessage('설정을 저장했어요.') });
    if (askChanged) updateAsk.mutate({ answer_threshold: nextConfidence }, { onSuccess: (res) => onJob(res.job_id) });
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="mt-3 flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <label htmlFor="set-soon" className={cardLabel}>
          임박 기준 (영업일)
        </label>
        <input id="set-soon" type="number" min={1} value={soonDays} onChange={(e) => setSoonDays(e.target.value)} className={cardField} />
      </div>
      <div className="flex flex-col gap-1">
        <label htmlFor="set-confidence" className={cardLabel}>
          물어보기 확신 기준값 (0~1)
        </label>
        <input
          id="set-confidence"
          type="number"
          min={0}
          max={1}
          step="0.01"
          value={confidence}
          onChange={(e) => setConfidence(e.target.value)}
          disabled={thresholdState !== 'ready'}
          placeholder={thresholdState === 'loading' ? '불러오는 중' : thresholdState === 'error' ? '물어보기 서비스에 연결하지 못했어요' : undefined}
          className={`${cardField} disabled:opacity-50`}
        />
      </div>
      <div className="flex flex-col gap-1">
        <label htmlFor="set-retention" className={cardLabel}>
          질문 기록 보관 일수 (비우면 삭제 안 함)
        </label>
        <input id="set-retention" type="number" min={1} value={retention} onChange={(e) => setRetention(e.target.value)} className={cardField} />
      </div>
      {(localError || serverError) && (
        <p role="alert" className="text-xs font-medium text-red-800 dark:text-red-300">
          {localError ?? errorText(serverError)}
        </p>
      )}
      {message && (
        <p role="status" className={cardDesc}>
          {message}
        </p>
      )}
      <div className="flex justify-end">
        <button type="submit" disabled={pending} className={`${cardButton} bg-orange-600 text-white`}>
          저장
        </button>
      </div>
    </form>
  );
}
