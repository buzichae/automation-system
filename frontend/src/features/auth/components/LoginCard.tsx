import { useId, type FormEvent } from 'react';
import type { LoginInput } from '../api';

type LoginCardProps = {
  onSubmit: (input: LoginInput) => void;
  /** 오류 문구. 있으면 오류 상태(시안: 라이트 rose-400 테두리·문구 / 다크 red-400 문구) */
  error?: string | null;
  /** 세션 만료 등 안내 문구. 오류가 아니므로 중립 색으로 표시 */
  notice?: string | null;
  /** 요청 중이면 버튼을 비활성화 */
  pending?: boolean;
  logoSrc?: string;
};

const PW = "font-['Pretendard']";
const SU = "font-['SUITE']";

export function LoginCard({ onSubmit, error = null, notice = null, pending = false, logoSrc = `${import.meta.env.BASE_URL}logo.svg` }: LoginCardProps) {
  const emailId = useId();
  const pwId = useId();
  const errId = useId();

  function handleSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    onSubmit({ email: String(form.get('email') ?? ''), password: String(form.get('password') ?? '') });
  }

  const border = error ? 'border-rose-400 dark:border-greyscale-300' : 'border-stone-300';
  const field = `self-stretch h-10 relative bg-white rounded-lg border ${border} px-3 text-sm text-zinc-900 outline-none focus-visible:ring-2 focus-visible:ring-orange-600`;
  const label = `self-stretch justify-start text-stone-500 dark:text-greyscale-400 text-xs font-medium ${PW} leading-5`;
  // 시안: 다크 기본 상태에서만 비밀번호 라벨이 semibold
  const pwLabel = error
    ? label
    : `self-stretch justify-start text-stone-500 dark:text-greyscale-400 text-xs font-medium dark:font-semibold ${PW} leading-5`;

  return (
    <div className="w-96 p-7 bg-white dark:bg-brand-dark-card rounded-lg shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] outline outline-[0.50px] outline-offset-[-0.50px] outline-white dark:outline-greyscale-300 inline-flex flex-col justify-start items-start gap-2.5 overflow-hidden">
      <div className="self-stretch flex flex-col justify-start items-start gap-4">
        <div className="self-stretch flex flex-col justify-start items-start gap-4">
          <div className="size-12 px-1 py-[3px] bg-orange-600 rounded-lg inline-flex justify-start items-center gap-2.5 overflow-hidden">
            <img className="flex-1 self-stretch" src={logoSrc} alt="" />
          </div>
          <div className="self-stretch flex flex-col justify-start items-start gap-1">
            <h1 className={`self-stretch justify-start text-black dark:text-greyscale-50 text-xl font-bold ${SU} leading-7`}>로그인</h1>
            <p className={`self-stretch justify-start text-stone-500 dark:text-greyscale-400 text-xs font-medium ${PW} leading-5`}>
              로그인 후 인증 단계가 존재합니다.
            </p>
          </div>
          {notice && (
            <p role="status" className={`self-stretch justify-start text-stone-500 dark:text-greyscale-400 text-xs font-medium ${PW} leading-5`}>
              {notice}
            </p>
          )}
        </div>

        <form onSubmit={handleSubmit} noValidate className="self-stretch flex flex-col justify-start items-start gap-2">
          <div className="self-stretch flex flex-col justify-start items-start gap-3.5">
            <div className="self-stretch flex flex-col justify-start items-start gap-[5px]">
              <label htmlFor={emailId} className={label}>이메일</label>
              <input id={emailId} name="email" type="email" autoComplete="username" required
                     aria-invalid={error ? true : undefined} aria-describedby={errId} className={field} />
            </div>
            <div className="self-stretch flex flex-col justify-start items-start gap-[5px]">
              <label htmlFor={pwId} className={pwLabel}>비밀번호</label>
              <input id={pwId} name="password" type="password" autoComplete="current-password" required
                     aria-invalid={error ? true : undefined} aria-describedby={errId} className={field} />
              <div id={errId} role="alert" className="w-80 h-4 relative">
                {error && (
                  <div className={`w-80 left-0 top-0 absolute justify-start text-rose-400 dark:text-red-400 text-xs font-medium dark:font-semibold ${PW} leading-5`}>
                    {error}
                  </div>
                )}
              </div>
            </div>
          </div>

          <button type="submit" disabled={pending} aria-busy={pending || undefined}
                  className="self-stretch h-9 px-28 py-1.5 bg-orange-600 dark:active:bg-orange-400 rounded-lg inline-flex justify-center items-center gap-2.5 overflow-hidden cursor-pointer disabled:cursor-wait focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600">
            <span className={`text-center justify-start text-stone-50 text-xs font-semibold ${PW} leading-5`}>로그인</span>
          </button>
        </form>
      </div>
    </div>
  );
}
