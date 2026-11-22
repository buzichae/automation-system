import { useState, type FormEvent } from 'react';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { ApiError } from '@/lib/api/errors';
import type { SettingsPatch, SystemSettings } from '../api';
import { useSendAlertTest, useSettings, useUpdateSettings } from '../hooks';
import { alert, button, field, label, notice, sectionTitle } from '../styles';

function errorText(e: unknown) {
  return e instanceof ApiError ? e.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
}

/**
 * 시스템 설정 중 시안 4칸에 없는 것 (4칸 아래 「추가 설정」, 사용자 결정 11/22):
 * 허용 이메일 도메인 · 알림 발송 시각 + 서버 환경변수로 정해지는 읽기 전용 값 + 알림 테스트.
 * 임박 기준·보관 일수는 위 「설정」 칸에서 고친다.
 */
export function ServerSettingsSection() {
  const settings = useSettings();
  // 저장하면 값이 바뀌어 폼이 새로 그려지므로 안내 문구는 여기 둔다
  const [message, setMessage] = useState<string | null>(null);
  if (settings.isPending) return <LoadingState label="설정을 불러오는 중" rows={4} />;
  if (settings.isError) return <ErrorState title="설정을 불러오지 못했어요." onRetry={() => void settings.refetch()} />;
  return <SettingsForm key={JSON.stringify(settings.data)} settings={settings.data} message={message} setMessage={setMessage} />;
}

type SettingsFormProps = {
  settings: SystemSettings;
  message: string | null;
  setMessage: (message: string | null) => void;
};

function SettingsForm({ settings, message, setMessage }: SettingsFormProps) {
  const update = useUpdateSettings();
  const alertTest = useSendAlertTest();
  const [domains, setDomains] = useState(settings.allowedDomains.join(', '));
  const [sendTime, setSendTime] = useState(settings.alertSendTime);

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setMessage(null);

    // 바뀐 필드만 보낸다
    const nextDomains = domains.split(',').map((d) => d.trim()).filter(Boolean);
    const patch: SettingsPatch = {};
    if (nextDomains.join(',') !== settings.allowedDomains.join(',')) patch.allowedDomains = nextDomains;
    if (sendTime !== settings.alertSendTime) patch.alertSendTime = sendTime;
    if (Object.keys(patch).length === 0) return setMessage('바뀐 내용이 없어요.');
    update.mutate(patch, { onSuccess: () => setMessage('설정을 저장했어요.') });
  }

  const readOnly: [string, string][] = [
    ['로그인 방식', settings.authMode],
    ['알림 채널', settings.alertChannel],
    ['웹훅', settings.webhookConfigured ? '설정됨 (주소는 보이지 않아요)' : '설정 안 됨'],
    ['시간대', settings.timezone],
  ];

  return (
    <div className="flex flex-col gap-10">
      <form onSubmit={handleSubmit} noValidate className="flex max-w-xl flex-col gap-4">
        <h3 className={sectionTitle}>알림·로그인 설정</h3>
        <div className="flex flex-col gap-1">
          <label htmlFor="set-domains" className={label}>
            허용 이메일 도메인 (쉼표로 구분)
          </label>
          <input id="set-domains" value={domains} onChange={(e) => setDomains(e.target.value)} placeholder="example.com" className={field} />
        </div>
        <div className="flex w-56 flex-col gap-1">
          <label htmlFor="set-time" className={label}>
            알림 발송 시각
          </label>
          <input id="set-time" type="time" value={sendTime} onChange={(e) => setSendTime(e.target.value)} className={field} />
        </div>
        {update.isError && (
          <p role="alert" className={alert}>
            {errorText(update.error)}
          </p>
        )}
        {message && (
          <p role="status" className={notice}>
            {message}
          </p>
        )}
        <div>
          <button type="submit" disabled={update.isPending} className={`${button} bg-orange-600`}>
            저장
          </button>
        </div>
      </form>

      <section aria-labelledby="readonly-title" className="flex max-w-xl flex-col gap-3">
        <h3 id="readonly-title" className={sectionTitle}>
          서버 설정 (보기만)
        </h3>
        <dl className="grid grid-cols-[8rem_1fr] gap-x-6 gap-y-2 text-base">
          {readOnly.map(([k, v]) => (
            <div key={k} className="contents">
              <dt className="font-semibold text-zinc-600 dark:text-greyscale-400">{k}</dt>
              <dd className="font-medium text-zinc-900 dark:text-greyscale-50">{v}</dd>
            </div>
          ))}
        </dl>
        <div className="flex flex-wrap items-center gap-3">
          <button
            type="button"
            disabled={alertTest.isPending || !settings.webhookConfigured}
            onClick={() => alertTest.mutate()}
            className={`${button} bg-zinc-600`}
          >
            알림 테스트 보내기
          </button>
          {!settings.webhookConfigured && <span className={notice}>웹훅이 설정되어 있지 않아 보낼 수 없어요.</span>}
          {alertTest.isSuccess && (
            <span role="status" className={notice}>
              테스트 알림을 보냈어요. 알림 채널을 확인해 주세요.
            </span>
          )}
          {alertTest.isError && (
            <span role="alert" className={alert}>
              {errorText(alertTest.error)}
            </span>
          )}
        </div>
      </section>
    </div>
  );
}
