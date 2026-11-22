import { Navigate, useNavigate } from 'react-router';
import { paths } from '@/app/paths';
import { useLogout, useMe } from '../hooks';

const PW = "font-['Pretendard']";

/** 승인 대기 화면 (시안: 가입 진행 2단계 + 계정 정보 박스). 승인되면 내 할 일로 보낸다. */
export function PendingPage() {
  const navigate = useNavigate();
  const { data, isPending, isError, refetch, isFetching } = useMe();
  const logout = useLogout();

  if (isPending) return <p role="status" className="text-sm text-stone-500 dark:text-greyscale-400">불러오는 중…</p>;
  if (isError || !data) {
    return (
      <p role="alert" className="text-sm text-rose-400 dark:text-red-400">
        내 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.
      </p>
    );
  }
  if (data.user.status !== 'PENDING') return <Navigate to={paths.myTasks} replace />;

  const { email, name } = data.user;
  const ink = 'text-zinc-900 dark:text-greyscale-50';
  const button =
    'h-9 px-4 rounded-lg text-xs font-semibold cursor-pointer disabled:cursor-wait focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';

  async function handleLogout() {
    await logout.mutateAsync().catch(() => undefined);
    navigate(paths.login, { replace: true });
  }

  return (
    <div className="w-96 max-w-full p-7 bg-white dark:bg-brand-dark-card rounded-lg shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] dark:outline dark:outline-[0.50px] dark:outline-offset-[-0.50px] dark:outline-greyscale-300 flex flex-col gap-4">
      <div className="flex items-center gap-4">
        <div className="size-12 px-1 py-[3px] bg-orange-600 rounded-lg flex items-center overflow-hidden">
          <img className="flex-1 self-stretch" src={`${import.meta.env.BASE_URL}logo.svg`} alt="" />
        </div>
        <div className="flex-1">
          <div className={`${ink} text-lg font-bold leading-6 ${PW}`}>AX 포털</div>
          <div className={`text-stone-500 text-xs font-medium leading-5 ${PW}`}>IT Lab</div>
        </div>
      </div>

      <ol aria-label="가입 진행 단계" className="flex items-start justify-center">
        <li className="flex flex-col items-center gap-1 w-16">
          <span className="size-8 rounded-full bg-green-600 text-white flex items-center justify-center text-sm" aria-hidden="true">✓</span>
          <span className={`${ink} text-sm font-medium text-center ${PW}`}>로그인 신청</span>
        </li>
        <li aria-hidden="true" className="w-24 h-0.5 mt-4 bg-orange-600" />
        <li aria-current="step" className="flex flex-col items-center gap-1 w-16">
          <span className="size-8 rounded-full bg-orange-600 text-white flex items-center justify-center text-lg font-medium" aria-hidden="true">2</span>
          <span className={`${ink} text-sm font-medium text-center ${PW}`}>승인 대기 중</span>
        </li>
      </ol>

      <div className="flex flex-col gap-2">
        <h1 className={`${ink} text-lg font-bold leading-7 text-center ${PW}`}>권한 승인을 기다리고 있어요</h1>
        <div className="p-4 bg-neutral-100 rounded-lg outline outline-1 outline-offset-[-1px] outline-gray-200">
          <dl className="flex flex-col gap-1.5">
            <div className="flex items-center">
              <dt className={`w-14 text-neutral-500 text-xs font-medium leading-4 ${PW}`}>이메일</dt>
              <dd className={`text-zinc-900 text-xs font-medium leading-4 ${PW}`}>{email}</dd>
            </div>
            {name && (
              <div className="flex items-center">
                <dt className={`w-14 text-neutral-500 text-xs font-medium leading-4 ${PW}`}>이름</dt>
                <dd className={`text-zinc-900 text-xs font-medium leading-4 ${PW}`}>{name}</dd>
              </div>
            )}
          </dl>
        </div>
      </div>

      <div className="flex gap-2">
        <button type="button" onClick={() => void refetch()} disabled={isFetching}
                className={`${button} flex-1 bg-orange-600 text-stone-50 ${PW}`}>
          승인 상태 새로고침
        </button>
        <button type="button" onClick={() => void handleLogout()} disabled={logout.isPending}
                className={`${button} flex-1 bg-zinc-100 text-zinc-900 dark:bg-greyscale-800 dark:text-greyscale-50 ${PW}`}>
          다른 계정으로 로그인
        </button>
      </div>
    </div>
  );
}
