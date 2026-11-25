import { Moon, Sun } from 'lucide-react';
import { Link } from 'react-router';
import { ROLE_LABEL } from '@/features/admin/users';
import { useBusinesses } from '@/features/admin/master';
import { useMe } from '@/features/auth';
import { useBusinessStore } from '@/stores/business';
import { useThemeStore } from '@/stores/theme';
import { paths } from '../paths';

const ALL_BUSINESS = '';

/** 시안의 상단 바: 로고 · 사업 전환 · 다크 모드 전환 · 사용자 이름과 역할 */
export function TopBar() {
  const { data: me } = useMe();
  const { data: businesses, isError } = useBusinesses();
  const business = useBusinessStore((s) => s.business);
  const setBusiness = useBusinessStore((s) => s.setBusiness);
  const theme = useThemeStore((s) => s.theme);
  const toggleTheme = useThemeStore((s) => s.toggleTheme);
  const ThemeIcon = theme === 'dark' ? Sun : Moon;

  const options = (businesses?.items ?? []).filter((b) => b.active).sort((a, b) => a.order - b.order);
  const role = me?.user.roles[0]?.role;

  return (
    // 모바일 시안 없음(임시): md 미만에서는 간격·제목 글자를 줄이고 역할을 숨긴다. md 이상은 시안 그대로
    <header className="h-14 w-full shrink-0 bg-white dark:bg-brand-dark-card shadow-[0px_0px_6px_0px_rgba(0,0,0,0.25)] flex items-center gap-2 px-3 md:gap-4 md:px-[22px] relative z-20">
      <Link to={paths.myTasks} className="flex shrink-0 items-center gap-2 md:gap-3 rounded-lg focus-visible:outline-2 focus-visible:outline-orange-600">
        {/* 시안: 로고는 위에서 6px (글자보다 2px 위) */}
        <img src={`${import.meta.env.BASE_URL}logo.svg`} alt="" className="relative -top-0.5 size-8 md:size-10 rounded-lg" />
        <span className="whitespace-nowrap text-xl leading-8 md:text-3xl md:leading-10 font-normal text-black dark:text-greyscale-50">AX 포털</span>
      </Link>
      <span className="flex-1" />
      <label className="flex items-center">
        <span className="sr-only">사업 선택</span>
        <select
          value={business ?? ALL_BUSINESS}
          onChange={(e) => setBusiness(e.target.value === ALL_BUSINESS ? null : e.target.value)}
          disabled={isError}
          className="h-9 max-w-32 md:max-w-none pl-2 pr-1 py-1 bg-brand-grey rounded-sm text-brand-black text-base md:text-lg font-medium leading-7 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          <option value={ALL_BUSINESS}>전체 사업</option>
          {options.map((b) => (
            <option key={b.id} value={b.name}>{b.name}</option>
          ))}
        </select>
      </label>
      <div className="flex min-w-0 items-center gap-2 md:gap-2.5">
        <button
          type="button"
          onClick={toggleTheme}
          aria-label={theme === 'dark' ? '라이트 모드로 바꾸기' : '다크 모드로 바꾸기'}
          className="p-0.5 rounded-full outline outline-[0.5px] -outline-offset-[0.5px] outline-brand-grey text-zinc-900 dark:text-greyscale-50 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          <span className="flex size-6 items-center justify-center">
            <ThemeIcon aria-hidden="true" className="size-5" />
          </span>
        </button>
        {me && (
          <div className="flex min-w-0 items-center gap-1.5 text-sm md:text-base font-medium leading-6">
            <span className="truncate whitespace-nowrap text-zinc-900 dark:text-greyscale-50">{me.user.name}</span>
            {role && <span className="hidden md:inline whitespace-nowrap text-stone-500 dark:text-greyscale-200">{ROLE_LABEL[role]}</span>}
          </div>
        )}
      </div>
    </header>
  );
}
