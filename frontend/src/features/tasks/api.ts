import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Paged, Task, TaskDetail, TaskStatus } from '@/types/api';

/** 내 할 일·리더 할 일 목록이 함께 쓰는 필터 */
export type TaskFilters = {
  business?: string;
  status?: TaskStatus[];
  courseId?: number;
  /** 업무 단계 이름 (서버 문자열 그대로) */
  stage?: string;
  /** 마감일 범위 YYYY-MM-DD */
  from?: string;
  to?: string;
  /** true: 완료만 / false: 미완료만 */
  done?: boolean;
  /** 할 일 이름 검색 */
  q?: string;
  page?: number;
  size?: number;
  /** 예: dueDate,asc (상시는 맨 뒤) */
  sort?: string;
};

export type MyTasksQuery = TaskFilters & {
  /** 상태 계산 기준일 (기본 오늘) */
  date?: string;
  /** area: 자기 업무 영역(기본) / all: 전체 */
  scope?: 'area' | 'all';
};

export type WeekDay = {
  date: string;
  count: number;
  hasOverdue: boolean;
  /** 공휴일·휴무일 이름, 평일이면 null */
  nonWorkingReason: string | null;
};

/** 담당자 홈 집계. 상시 업무는 counts·month·past에서 빠진다 */
export type AssigneeHome = {
  asOf: string;
  counts: { overdue: number; dueSoon: number; awaitingReview: number; courses: number };
  /** 이번 달 마감과 그중 완료 수 */
  month: { due: number; done: number };
  /** 오늘 이전 마감 전체와 그중 완료 수(처리율) */
  past: { due: number; done: number };
  nextTask: Task | null;
  /** 이번 주 월~금 5건 */
  week: WeekDay[];
};

/** 담당자 홈 숫자와 이번 주 마감. business가 없으면 전체 사업 */
export function getAssigneeHome(business?: string) {
  return api<AssigneeHome>(`/home/assignee${toQueryString({ business })}`);
}

/** 내 할 일 (마감순) */
export function getMyTasks(query: MyTasksQuery = {}) {
  return api<Paged<Task>>(`/tasks/my${toQueryString(query)}`);
}

/** 할 일 상세 + 처리 기록 + 서버가 판단한 버튼 권한 */
export function getTask(id: number) {
  return api<TaskDetail>(`/tasks/${id}`);
}

/** 완료 처리. 리더·관리자가 하면 서버가 대신 처리로 기록한다 */
export function completeTask(id: number, memo?: string) {
  return api<TaskDetail>(`/tasks/${id}/complete`, {
    method: 'POST',
    body: JSON.stringify(memo ? { memo } : {}),
  });
}

/** 상시 업무에 확인 메모를 남긴다 (완료 상태는 바뀌지 않음) */
export function addTaskMemo(id: number, memo: string) {
  return api<TaskDetail>(`/tasks/${id}/memo`, { method: 'POST', body: JSON.stringify({ memo }) });
}

/** 완료 취소: 처리한 사람보다 한 단계 위 역할만 가능. 리더 확인도 함께 풀리고 기록은 남는다 */
export function cancelTask(id: number) {
  return api<TaskDetail>(`/tasks/${id}/cancel`, { method: 'POST' });
}

/** 리더 확인: 완료된 할 일을 확인한다 (자기 범위·폐쇄된 조직 포함) */
export function reviewTask(id: number) {
  return api<TaskDetail>(`/tasks/${id}/review`, { method: 'POST' });
}

/** 리더 확인만 취소(관리자). 완료는 그대로이고 다시 확인 대기가 된다 */
export function cancelTaskReview(id: number) {
  return api<TaskDetail>(`/tasks/${id}/review/cancel`, { method: 'POST' });
}

/**
 * 확인 필요 해결 표시(확인 범위의 리더·관리자). 완료·확인·마감은 그대로 두고 표시만 끈다.
 * 메모는 선택이며 처리 기록에 남는다. 이미 해결됐으면 409 `TASK_NOT_NEEDS_ATTENTION`
 */
export function resolveTaskAttention(id: number, memo?: string) {
  return api<TaskDetail>(`/tasks/${id}/attention/resolve`, {
    method: 'POST',
    body: JSON.stringify(memo ? { memo } : {}),
  });
}

/**
 * 공통 업무 「내가 맡기」. 이미 내가 맡았으면 그대로 200,
 * 다른 사람이 먼저 맡았으면 409 `TASK_ALREADY_CLAIMED`
 */
export function claimTask(id: number) {
  return api<TaskDetail>(`/tasks/${id}/claim`, { method: 'POST' });
}

/** 맡기 취소(맡은 본인 또는 확인 범위의 리더·관리자). 맡은 사람이 없으면 그대로 200 */
export function releaseTaskClaim(id: number) {
  return api<TaskDetail>(`/tasks/${id}/claim/cancel`, { method: 'POST' });
}

/**
 * 맡을 사람 지정(확인 범위의 리더·관리자). email이 null이면 비운다.
 * 그 과정 담당자가 아니면 422 `OWNER_NOT_ASSIGNEE`
 */
export function assignTaskOwner(id: number, email: string | null) {
  return api<TaskDetail>(`/tasks/${id}/owner`, { method: 'PUT', body: JSON.stringify({ email }) });
}

/** 일괄 확인 결과: 일부가 실패해도 항상 200이고 성공한 건은 반영된다 */
export type BulkReviewResult = {
  succeeded: number[];
  failed: { id: number; code: string }[];
};

export function reviewTasks(taskIds: number[]) {
  return api<BulkReviewResult>('/tasks/review', { method: 'POST', body: JSON.stringify({ taskIds }) });
}
