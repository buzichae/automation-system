import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { TaskDetail } from '@/types/api';
import { addTaskMemo, completeTask, getAssigneeHome, getMyTasks, getTask } from './api';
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
