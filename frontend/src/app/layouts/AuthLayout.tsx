import { Outlet } from 'react-router';

/** 로그인·승인 대기 화면의 바깥 프레임 (시안: bg-zinc-100 / 다크 bg-neutral-900, 가운데 정렬) */
export function AuthLayout() {
  return (
    <div className="min-h-screen w-full bg-zinc-100 dark:bg-brand-bg-dark flex justify-center items-center overflow-hidden">
      <Outlet />
    </div>
  );
}
