import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Paged, Task, TaskDetail, TaskStage, TaskStatus } from '@/types/api';

export type MyTasksQuery = {
  /** 상태 계산 기준일 (기본 오늘) */
  date?: string;
  /** area: 자기 업무 영역(기본) / all: 전체 */
  scope?: 'area' | 'all';
  business?: string;
  status?: TaskStatus[];
  courseId?: number;
  stage?: TaskStage;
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
