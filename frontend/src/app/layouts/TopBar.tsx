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
    <header className="h-14 w-full shrink-0 bg-white dark:bg-zinc-900 shadow-[0px_0px_6px_0px_rgba(0,0,0,0.25)] flex items-center gap-4 px-[22px] relative z-20">
      <Link to={paths.myTasks} className="flex items-center gap-3 rounded-lg focus-visible:outline-2 focus-visible:outline-orange-600">
        {/* 시안: 로고는 위에서 6px (글자보다 2px 위) */}
        <img src={`${import.meta.env.BASE_URL}logo.svg`} alt="" className="relative -top-0.5 size-10 rounded-lg" />
        <span className="text-3xl leading-10 font-normal text-black dark:text-stone-50">AX 포털</span>
      </Link>
      <span className="flex-1" />
      <label className="flex items-center">
        <span className="sr-only">사업 선택</span>
        <select
          value={business ?? ALL_BUSINESS}
          onChange={(e) => setBusiness(e.target.value === ALL_BUSINESS ? null : e.target.value)}
          disabled={isError}
          className="h-9 pl-2 pr-1 py-1 bg-stone-200 dark:bg-zinc-700 rounded-sm text-zinc-900 dark:text-stone-50 text-lg font-medium leading-7 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          <option value={ALL_BUSINESS}>전체 사업</option>
          {options.map((b) => (
            <option key={b.id} value={b.name}>{b.name}</option>
          ))}
        </select>
      </label>
      <div className="flex items-center gap-2.5">
        <button
          type="button"
          onClick={toggleTheme}
          aria-label={theme === 'dark' ? '라이트 모드로 바꾸기' : '다크 모드로 바꾸기'}
          className="p-0.5 rounded-full outline outline-[0.5px] -outline-offset-[0.5px] outline-stone-200 dark:outline-zinc-600 text-zinc-900 dark:text-stone-50 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600"
        >
          <span className="flex size-6 items-center justify-center">
            <ThemeIcon aria-hidden="true" className="size-5" />
          </span>
        </button>
        {me && (
          <div className="flex items-center gap-1.5 text-base font-medium leading-6">
            <span className="text-zinc-900 dark:text-stone-50">{me.user.name}</span>
            {role && <span className="text-stone-500">{ROLE_LABEL[role]}</span>}
          </div>
        )}
      </div>
    </header>
  );
}
