import { cn } from '@/lib/utils';
import { useJob } from '../hooks';

type JobStatusNoticeProps = {
  /** null이면 아무것도 보이지 않는다 */
  jobId: string | null;
  /** 반영을 기다리는 동안 */
  pendingText: string;
  /** 반영이 끝났을 때 */
  doneText: string;
  className?: string;
};

/**
 * 지식 등록·수정(202 job_id)의 반영 상태 안내. 끝날 때까지 2초마다 다시 묻고(보이는 탭에서만),
 * done이 되면 지식 전체·문서 목록이 다시 불러와진다(`useJob`).
 */
export function JobStatusNotice({ jobId, pendingText, doneText, className }: JobStatusNoticeProps) {
  const job = useJob(jobId);
  if (!jobId) return null;
  const status = job.data?.status;
  const failed = status === 'error' || job.isError;
  return (
    <p role="status" className={cn('text-base font-medium', failed ? 'text-red-800 dark:text-red-300' : 'text-zinc-600 dark:text-greyscale-400', className)}>
      {status === 'done' ? doneText : failed ? `반영하지 못했어요. ${job.data?.error?.message ?? ''}` : pendingText}
    </p>
  );
}
