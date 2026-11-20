import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { TaskDetail } from '@/types/api';
import {
  addTaskMemo,
  assignTaskOwner,
  cancelTask,
  cancelTaskReview,
  claimTask,
  completeTask,
  getAssigneeHome,
  getMyTasks,
  getTask,
  releaseTaskClaim,
  resolveTaskAttention,
  reviewTask,
  reviewTasks,
} from './api';
import type { MyTasksQuery } from './api';
import { tasksKeys } from './keys';

export function useAssigneeHome(business?: string) {
  return useQuery({ queryKey: tasksKeys.home(business), queryFn: () => getAssigneeHome(business) });
}

export function useMyTasks(query: MyTasksQuery = {}) {
  return useQuery({
    queryKey: tasksKeys.my(query),
    queryFn: () => getMyTasks(query),
    placeholderData: keepPreviousData,
  });
}

/** 상세 패널은 주소(?task=123)로 열리므로 id가 없으면 요청하지 않는다 */
export function useTaskDetail(id: number | null) {
  return useQuery({
    queryKey: tasksKeys.detail(id ?? 0),
    queryFn: () => getTask(id as number),
    enabled: id !== null,
  });
}

/**
 * 완료·메모 응답은 갱신된 상세 전체라서 상세 캐시에 바로 넣고,
 * 목록·홈 집계는 다시 불러오게 표시한다.
 */
function useAfterTaskChange() {
  const queryClient = useQueryClient();
  return (detail: TaskDetail) => {
    queryClient.setQueryData(tasksKeys.detail(detail.id), detail);
    void queryClient.invalidateQueries({
      queryKey: tasksKeys.all,
      predicate: (query) => query.queryKey[1] !== 'detail',
    });
  };
}

export function useCompleteTask() {
  const afterChange = useAfterTaskChange();
  return useMutation({
    mutationFn: ({ id, memo }: { id: number; memo?: string }) => completeTask(id, memo),
    onSuccess: afterChange,
  });
}

export function useAddTaskMemo() {
  const afterChange = useAfterTaskChange();
  return useMutation({
    mutationFn: ({ id, memo }: { id: number; memo: string }) => addTaskMemo(id, memo),
    onSuccess: afterChange,
  });
}

export function useCancelTask() {
  const afterChange = useAfterTaskChange();
  return useMutation({ mutationFn: cancelTask, onSuccess: afterChange });
}

export function useReviewTask() {
  const afterChange = useAfterTaskChange();
  return useMutation({ mutationFn: reviewTask, onSuccess: afterChange });
}

export function useCancelTaskReview() {
  const afterChange = useAfterTaskChange();
  return useMutation({ mutationFn: cancelTaskReview, onSuccess: afterChange });
}

/**
 * 공통 업무 맡기·취소·지정. 맡은 사람이 바뀌면 다른 담당자의 「내 할 일」·홈 집계도 바뀌어 목록을 다시 불러온다.
 * 실패하면(그 사이 다른 사람이 맡음 등) 상세를 다시 불러와 지금 맡은 사람을 보여 준다.
 */
function useRefetchDetailOnError() {
  const queryClient = useQueryClient();
  return (id: number) => void queryClient.invalidateQueries({ queryKey: tasksKeys.detail(id) });
}

export function useClaimTask() {
  const afterChange = useAfterTaskChange();
  const refetch = useRefetchDetailOnError();
  return useMutation({ mutationFn: claimTask, onSuccess: afterChange, onError: (_e, id) => refetch(id) });
}

export function useReleaseTaskClaim() {
  const afterChange = useAfterTaskChange();
  const refetch = useRefetchDetailOnError();
  return useMutation({ mutationFn: releaseTaskClaim, onSuccess: afterChange, onError: (_e, id) => refetch(id) });
}

export function useAssignTaskOwner() {
  const afterChange = useAfterTaskChange();
  const refetch = useRefetchDetailOnError();
  return useMutation({
    mutationFn: ({ id, email }: { id: number; email: string | null }) => assignTaskOwner(id, email),
    onSuccess: afterChange,
    onError: (_e, { id }) => refetch(id),
  });
}

/**
 * 일괄 확인은 응답에 상세가 없으므로 할 일 관련 쿼리를 모두 다시 불러오게 한다.
 * 리더 홈·목록 키도 tasksKeys.all 아래에 있어 함께 갱신된다.
 */
export function useReviewTasks() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: reviewTasks,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
  });
}

/**
 * 확인 필요 해결 표시. 배지가 목록·리더 홈에서도 사라지도록 목록을 다시 불러온다.
 * 실패하면(그 사이 다른 사람이 해결함 등) 상세를 다시 불러와 지금 상태를 보여 준다.
 */
export function useResolveTaskAttention() {
  const afterChange = useAfterTaskChange();
  const refetch = useRefetchDetailOnError();
  return useMutation({
    mutationFn: ({ id, memo }: { id: number; memo?: string }) => resolveTaskAttention(id, memo),
    onSuccess: afterChange,
    onError: (_e, { id }) => refetch(id),
  });
}
