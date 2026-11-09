import { Navigate, Outlet } from 'react-router';
import { useMe } from '@/features/auth';
import { paths } from './paths';

/**
 * 보호된 라우트 앞에 두는 가드. 로그인 여부·승인 대기 상태만 가른다.
 * 401/비활성 계정 응답은 lib/api/client.ts가 이미 로그인 화면으로 보내므로 여기서는 다루지 않는다.
 * 세부 권한(리더 보기·확인/보기만 등)은 각 화면이 서버의 permissions로 가른다.
 */
export function RequireAuth() {
  const { data, isPending, isError } = useMe();

  if (isPending) {
    return (
      <div role="status" className="min-h-screen w-full flex justify-center items-center text-stone-500 dark:text-stone-400 text-sm">
        불러오는 중…
      </div>
    );
  }

  if (isError || !data) return null;

  if (data.user.status === 'PENDING') return <Navigate to={paths.pending} replace />;

  return <Outlet />;
}
