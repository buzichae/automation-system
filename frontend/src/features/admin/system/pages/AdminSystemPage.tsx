import { AuditCard } from '../components/AuditCard';
import { AuditSearchSection } from '../components/AuditSearchSection';
import { ServerSettingsSection } from '../components/ServerSettingsSection';
import { SettingsCard } from '../components/SettingsCard';
import { TokenLogsSection } from '../components/TokenLogsSection';
import { TokensCard } from '../components/TokensCard';
import { TransferCard } from '../components/TransferCard';
import { sectionTitle } from '../styles';

/**
 * 시스템 (관리자, 시안 11/22): 한 화면에 4칸 — 데이터 내보내기·가져오기 / 서비스 토큰 / 설정 / 감사 로그.
 * 시안: 왼쪽 칸 406px, 칸 사이 가로 36px · 세로 13px, 윗줄 높이 341px. 좁은 화면에서는 한 줄씩 쌓인다.
 * 가져오기 미리보기 표는 4칸 아래 한 줄 전체로 나온다.
 * 시안에 없는 기능(허용 도메인·알림 발송 시각·서버 설정·알림 테스트·토큰 호출 기록·감사 로그 찾기)은
 * 4칸 아래 「추가 설정」에 둔다(사용자 결정 11/22, 디자이너 확인 중).
 */
export function AdminSystemPage() {
  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">시스템</h1>
      <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">설정, 서비스 토큰, 감사 로그</p>

      <div className="mt-6 grid grid-cols-1 gap-x-9 gap-y-3 lg:grid-cols-[406px_minmax(0,1fr)] lg:grid-rows-[341px_400px]">
        <TransferCard />
        <TokensCard />
        <SettingsCard />
        <AuditCard />
      </div>

      <section aria-labelledby="extra-title" className="mt-16 flex flex-col gap-10">
        <div className="flex flex-col">
          <h2 id="extra-title" className={sectionTitle}>
            추가 설정
          </h2>
          <p className="text-xs font-medium leading-4 text-zinc-600 dark:text-greyscale-400">알림·로그인 설정, 토큰 호출 기록, 감사 로그 찾기</p>
        </div>
        <ServerSettingsSection />
        <TokenLogsSection />
        <AuditSearchSection />
      </section>
    </div>
  );
}
