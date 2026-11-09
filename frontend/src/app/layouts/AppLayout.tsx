import { Link, Outlet, useNavigate } from 'react-router';
import { useLogout, useMe } from '@/features/auth';
import { paths } from '../paths';

/** 로그인 후 화면의 바깥 프레임: 상단 바(이름·로그아웃)와 승인 담당자용 메뉴. 임시 버전. */
export function AppLayout() {
  const navigate = useNavigate();
  const { data } = useMe();
  const logout = useLogout();

  const roles = data?.user.roles.map((r) => r.role) ?? [];
  const canApprove = roles.includes('ADMIN') || roles.includes('LEADER');

  async function handleLogout() {
    await logout.mutateAsync().catch(() => undefined);
    navigate(paths.login, { replace: true });
  }

  return (
    <div className="min-h-screen w-full bg-zinc-100 dark:bg-neutral-900 text-zinc-900 dark:text-stone-50">
      <header className="flex items-center gap-4 px-4 h-14 bg-white dark:bg-zinc-900 border-b border-stone-300 dark:border-stone-700">
        <Link to={paths.myTasks} className="font-bold focus-visible:outline-2 focus-visible:outline-orange-600">AX 포털</Link>
        <nav aria-label="주 메뉴" className="flex items-center gap-3 text-sm">
          <Link to={paths.myTasks} className="hover:text-orange-600">내 할 일</Link>
          {canApprove && <Link to={paths.adminUsers} className="hover:text-orange-600">가입 승인</Link>}
        </nav>
        <span className="flex-1" />
        {data && <span className="text-sm text-stone-500 dark:text-stone-400">{data.user.name}</span>}
        <button type="button" onClick={() => void handleLogout()} disabled={logout.isPending}
                className="h-8 px-3 rounded-lg text-xs font-semibold bg-zinc-100 dark:bg-neutral-800 cursor-pointer focus-visible:outline-2 focus-visible:outline-orange-600">
          로그아웃
        </button>
      </header>
      <main className="mx-auto max-w-5xl p-4">
        <Outlet />
      </main>
    </div>
  );
}
