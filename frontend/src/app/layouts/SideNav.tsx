import { LogOut } from 'lucide-react';
import { NavLink, useNavigate } from 'react-router';
import { useLogout } from '@/features/auth';
import { cn } from '@/lib/utils';
import { useRoleAccess } from '../useRoleAccess';
import { paths } from '../paths';

const linkClass = 'self-stretch p-2 rounded-sm text-xs font-semibold leading-5 whitespace-nowrap focus-visible:outline-2 focus-visible:outline-orange-600';

/** 시안의 사이드 메뉴(넓은 화면은 왼쪽 세로, 좁은 화면은 위쪽 가로). */
export function SideNav() {
  const navigate = useNavigate();
  const logout = useLogout();
  // 라우트 가드(RequireRole)와 같은 판정
  const { admin: isAdmin, leader: isLeader } = useRoleAccess();

  const groups = [
    [
      { to: paths.myTasks, label: '담당자 홈' },
      { to: paths.courses, label: '과정별 할 일' },
      { to: paths.notices, label: '공지' },
      { to: paths.docs, label: '문서' },
    ],
    // 리더·관리자 묶음 (시안: 구분선 아래)
    ...(isLeader
      ? [
          [
            { to: paths.leader, label: '리더 홈' },
            { to: paths.adminUsers, label: '가입 승인' },
          ],
        ]
      : []),
    // 관리자 묶음 (시안: 두 번째 구분선 아래)
    ...(isAdmin
      ? [
          [
            { to: paths.adminCourses, label: '과정, 담당 배정' },
            { to: paths.adminImport, label: '과정 가져오기' },
            { to: paths.adminTemplates, label: '할 일 템플릿' },
            { to: paths.adminUsers, label: '사용자와 승인' },
            { to: paths.adminDocs, label: '문서 업로드' },
            { to: paths.adminAsk, label: '물어보기 관리' },
            { to: paths.adminMaster, label: '기준 관리' },
            { to: paths.adminSystem, label: '시스템 설정, 알림' },
          ],
        ]
      : []),
  ];

  async function handleLogout() {
    await logout.mutateAsync().catch(() => undefined);
    navigate(paths.login, { replace: true });
  }

  return (
    <aside className="flex items-center bg-white lg:flex-col lg:items-stretch dark:bg-orange-600 shadow-[0px_0px_6px_0px_rgba(0,0,0,0.25)] lg:mt-[3px] lg:w-56 lg:shrink-0 relative z-10">
      {/* 모바일 시안 없음(임시): lg 미만에서는 메뉴를 한 줄로 두고 가로로 넘긴다(관리자는 메뉴가 15개라 여러 줄이 되면 화면을 가린다).
          스크롤 막대는 숨기고(손가락·휠로 넘김), 로그아웃은 같은 줄 오른쪽 끝에 둔다 */}
      <nav aria-label="주 메뉴" className="flex min-w-0 flex-1 gap-5 overflow-x-auto whitespace-nowrap px-4 py-3 [scrollbar-width:none] lg:flex-none lg:flex-col lg:gap-0.5 lg:overflow-visible lg:whitespace-normal lg:px-0 lg:pb-0 lg:pt-[26px]">
        {groups.map((items, i) => (
          <div key={items[0].to} className="contents lg:flex lg:flex-col lg:gap-2.5">
            {i > 0 && <div className="hidden lg:block mx-6 h-px bg-gray-400 dark:bg-greyscale-50" />}
            <div className="contents lg:flex lg:flex-col lg:gap-5 lg:px-8">
              {items.map((item) => (
                <NavLink
                  key={item.to}
                  to={item.to}
                  className={({ isActive }) =>
                    cn(
                      linkClass,
                      isActive
                        ? 'bg-orange-100 text-orange-600'
                        : 'text-zinc-900 dark:text-greyscale-50 hover:bg-stone-100 dark:hover:bg-white/15',
                    )
                  }
                >
                  {item.label}
                </NavLink>
              ))}
            </div>
          </div>
        ))}
      </nav>
      {groups.length === 1 && <div className="hidden lg:block mx-6 mt-0.5 h-px bg-gray-400 dark:bg-greyscale-50" />}
      <div className="shrink-0 whitespace-nowrap px-4 py-3 lg:mt-auto lg:px-8 lg:pt-0 lg:pb-[30px]">
        <button
          type="button"
          onClick={() => void handleLogout()}
          disabled={logout.isPending}
          className={cn(linkClass, 'flex w-full items-center gap-2.5 text-left text-zinc-900 dark:text-greyscale-50 cursor-pointer hover:bg-stone-100 dark:hover:bg-white/15')}
        >
          로그아웃
          <LogOut aria-hidden="true" className="size-4" />
        </button>
      </div>
    </aside>
  );
}
