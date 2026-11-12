import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { askKeys } from '@/features/ask';
import { documentsKeys } from '@/features/documents';
import {
  getJob,
  getKnowledge,
  getUnansweredQuestions,
  resolveQuestion,
  saveExample,
  saveIntent,
  saveQa,
  updateAskSettings,
} from './api';
import { adminAskKeys } from './keys';

/** 몇 초 간격으로 다시 부르는 간격(밀리초) */
const JOB_POLL_MS = 2000;

export function useKnowledge() {
  return useQuery({ queryKey: adminAskKeys.knowledge(), queryFn: getKnowledge });
}

/**
 * 등록·수정은 202로 job_id만 돌려주고 검색 반영은 나중에 끝난다. 그래서 요청 직후가 아니라
 * 작업이 `done`이 된 시점에 지식 전체와 사용자 쪽 캐시(예시 질문·문서 목록)를 다시 불러온다.
 * jobId가 null이면 요청하지 않고, `done`·`error`가 되면 더 부르지 않는다.
 */
export function useJob(jobId: string | null) {
  const queryClient = useQueryClient();
  return useQuery({
    queryKey: adminAskKeys.job(jobId ?? ''),
    queryFn: async () => {
      const job = await getJob(jobId as string);
      if (job.status === 'done') {
        void queryClient.invalidateQueries({ queryKey: adminAskKeys.knowledge() });
        void queryClient.invalidateQueries({ queryKey: askKeys.all });
        void queryClient.invalidateQueries({ queryKey: documentsKeys.all });
      }
      return job;
    },
    enabled: jobId !== null,
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status === 'done' || status === 'error' ? false : JOB_POLL_MS;
    },
  });
}

/** 응답은 job_id뿐이므로 `useJob(job_id)`로 반영 상태를 따라간다 */
export function useSaveIntent() {
  return useMutation({ mutationFn: saveIntent });
}

export function useSaveExample() {
  return useMutation({ mutationFn: saveExample });
}

export function useSaveQa() {
  return useMutation({ mutationFn: saveQa });
}

export function useUpdateAskSettings() {
  return useMutation({ mutationFn: updateAskSettings });
}

export function useUnansweredQuestions() {
  return useQuery({ queryKey: adminAskKeys.questions(), queryFn: getUnansweredQuestions });
}

export function useResolveQuestion() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: resolveQuestion,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: adminAskKeys.questions() }),
  });
}
