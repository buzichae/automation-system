import { useUrlParam } from '@/lib/url-state';
import { cn } from '@/lib/utils';
import { AuditTab } from '../components/AuditTab';
import { SettingsTab } from '../components/SettingsTab';
import { TokensTab } from '../components/TokensTab';
import { TransferTab } from '../components/TransferTab';

type Tab = 'settings' | 'transfer' | 'tokens' | 'audit';

const TABS: { value: Tab; label: string }[] = [
  { value: 'settings', label: '설정' },
  { value: 'transfer', label: '내보내기·가져오기' },
  { value: 'tokens', label: '서비스 토큰' },
  { value: 'audit', label: '감사 로그' },
];

function isTab(value: string | null): value is Tab {
  return TABS.some((t) => t.value === value);
}

/**
 * 시스템 설정·알림 (관리자, **예시 화면 — 시안 전**). 다른 관리자 화면 모양을 따르고,
 * 내용이 많아 탭으로 나눈다. 고른 탭은 주소 쿼리(`?tab=`)에 둔다.
 */
export function AdminSystemPage() {
  const [tabParam, setTabParam] = useUrlParam('tab');
  const tab: Tab = isTab(tabParam) ? tabParam : 'settings';

  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-stone-50">시스템 설정, 알림</h1>
      <p className="text-xs font-medium leading-4 text-neutral-700 dark:text-stone-300">설정, 내보내기·가져오기, 서비스 토큰, 감사 로그를 관리해요.</p>

      <div role="tablist" aria-label="시스템 설정 구분" className="mt-6 flex flex-wrap gap-1 border-b border-gray-300 dark:border-zinc-700">
        {TABS.map((t) => (
          <button
            key={t.value}
            type="button"
            role="tab"
            aria-selected={tab === t.value}
            onClick={() => setTabParam(t.value === 'settings' ? null : t.value)}
            className={cn(
              '-mb-px border-b-2 px-4 py-2 text-base font-bold leading-6 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600',
              tab === t.value ? 'border-orange-600 text-orange-600' : 'border-transparent text-zinc-600 dark:text-stone-400 hover:text-zinc-900 dark:hover:text-stone-50',
            )}
          >
            {t.label}
          </button>
        ))}
      </div>

      <div role="tabpanel" aria-label={TABS.find((t) => t.value === tab)?.label} className="mt-8">
        {tab === 'settings' && <SettingsTab />}
        {tab === 'transfer' && <TransferTab />}
        {tab === 'tokens' && <TokensTab />}
        {tab === 'audit' && <AuditTab />}
      </div>
    </div>
  );
}
