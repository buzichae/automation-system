import { Link, Navigate, Outlet } from 'react-router';
import { EmptyState } from '@/components/common/EmptyState';
import { useMe } from '@/features/auth';
import { paths } from './paths';
import { useRoleAccess } from './useRoleAccess';

/**
 * 보호된 라우트 앞에 두는 가드. 로그인 여부·승인 대기 상태만 가른다.
 * 401/비활성 계정 응답은 lib/api/client.ts가 이미 로그인 화면으로 보내므로 여기서는 다루지 않는다.
 * 세부 권한(리더 보기·확인/보기만 등)은 각 화면이 서버의 permissions로 가른다.
 */
export function RequireAuth() {
  const { data, isPending, isError } = useMe();

  if (isPending) {
    return (
      <div role="status" className="min-h-screen w-full flex justify-center items-center text-stone-500 dark:text-greyscale-400 text-sm">
        불러오는 중…
      </div>
    );
  }

  if (isError || !data) return null;

  if (data.user.status === 'PENDING') return <Navigate to={paths.pending} replace />;

  return <Outlet />;
}

/**
 * 리더·관리자 화면 앞에 두는 가드 (`RequireAuth` 안쪽). 역할이 없으면 화면 대신 안내를 보인다.
 * 화면 분기용이며 실제 권한 판정은 서버가 한다(CLAUDE.md). 주소는 그대로 두어, 역할이 생긴 뒤 새로 고치면 바로 보인다.
 */
export function RequireRole({ role }: { role: 'leader' | 'admin' }) {
  const access = useRoleAccess();
  if (access[role]) return <Outlet />;
  return (
    <EmptyState
      title="이 화면을 볼 권한이 없어요."
      description={role === 'admin' ? '관리자만 볼 수 있는 화면이에요.' : '리더와 관리자만 볼 수 있는 화면이에요.'}
      action={<HomeLink />}
    />
  );
}

/** 안내 화면에서 담당자 홈으로 돌아가는 링크 (권한 없음·404가 같이 쓴다) */
export function HomeLink() {
  return (
    <Link
      to={paths.myTasks}
      className="mt-2 rounded-lg bg-orange-600 px-3 py-1 text-base font-bold leading-7 text-white focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600"
    >
      담당자 홈으로
    </Link>
  );
}
