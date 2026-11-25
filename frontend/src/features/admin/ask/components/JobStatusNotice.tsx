import { cn } from '@/lib/utils';
import { useJob } from '../hooks';

type JobStatusNoticeProps = {
  /** null이면 아무것도 보이지 않는다 */
  jobId: string | null;
  /** 반영을 기다리는 동안 (화면 읽기 프로그램용. 눈에는 시안 문구가 보인다) */
  pendingText: string;
  /** 반영이 끝났을 때 */
  doneText: string;
  className?: string;
};

/**
 * 지식 등록·수정(202 job_id)의 반영 상태 안내. 끝날 때까지 2초마다 다시 묻고(보이는 탭에서만),
 * done이 되면 지식 전체·문서 목록이 다시 불러와진다(`useJob`).
 * 반영하는 동안은 화면 가운데 안내 상자(시안), 끝나거나 실패하면 그 자리에 글자로 알린다.
 */
export function JobStatusNotice({ jobId, pendingText, doneText, className }: JobStatusNoticeProps) {
  const job = useJob(jobId);
  if (!jobId) return null;
  const status = job.data?.status;
  const failed = status === 'error' || job.isError;

  if (status !== 'done' && !failed) {
    return (
      <div className="pointer-events-none fixed inset-0 z-50 flex items-center justify-center p-4">
        {/* 시안: 489×208, 반투명 검정 상자, 그림 자리 128px(loading.svg) 아래 문구. 그림은 반영 중임을 보이려고 천천히 돌린다 */}
        <div
          role="status"
          className="flex h-52 w-[489px] max-w-full flex-col items-center justify-center overflow-hidden rounded-lg bg-neutral-900/75 px-4 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)]"
        >
          <img src={`${import.meta.env.BASE_URL}loading.svg`} alt="" className="size-32 animate-[spin_2s_linear_infinite] motion-reduce:animate-none" />
          <p aria-hidden="true" className="text-center text-2xl font-bold leading-[48px] text-slate-50 md:text-3xl">
            AI가 학습 반영 중 입니다...
          </p>
          <span className="sr-only">{pendingText}</span>
        </div>
      </div>
    );
  }

  return (
    <p role="status" className={cn('text-base font-medium', failed ? 'text-red-800 dark:text-red-300' : 'text-zinc-600 dark:text-greyscale-400', className)}>
      {status === 'done' ? doneText : `반영하지 못했어요. ${job.data?.error?.message ?? ''}`}
    </p>
  );
}
