import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Paged, Person, Role, ScopeType, Task, TaskLogAction } from '@/types/api';
import type { TaskFilters } from '@/features/tasks';

export type LeaderTasksQuery = TaskFilters & {
  /** leader: 내 리더 범위 / all: 전체(관리자) — 필수 */
  scope: 'leader' | 'all';
};

/** 처리 기록 한 줄 (리더 홈 피드) */
export type FeedItem = {
  logId: number;
  at: string;
  action: TaskLogAction;
  actor: Person;
  actorRole: Role;
  onBehalfOf: Person | null;
  memo: string;
  task: { id: number; name: string; courseName: string };
};

export type LeaderHome = {
  /** 내 리더 범위 (조직 단위·영역, 여러 개면 합침) */
  scopes: { scopeType: ScopeType; scopeValue: string | null }[];
  /** 전체 공개(폐쇄된) 조직 단위 이름 */
  publicOrgUnits: string[];
  /** 확인 대기 건수 */
  awaitingReview: number;
  /** 최근 6주, 오래된 주부터 */
  overdueTrend: { weekStart: string; weekEnd: string; count: number }[];
  /** 과정별 진행률 0~100 (상시 업무 제외) */
  courseProgress: { courseId: number; name: string; progress: number }[];
  /** 최근 처리 기록 첫 쪽 */
  feed: FeedItem[];
};

export type LeaderFeedQuery = {
  /** 사업 이름. 없으면 전체 사업 (리더 홈과 맞추려고 서버가 더한 선택 파라미터) */
  business?: string;
  page?: number;
  size?: number;
};

/** 리더·관리자용 할 일 목록. 확인 대기 목록은 scope=leader, status=AWAITING_REVIEW */
export function getLeaderTasks(query: LeaderTasksQuery) {
  return api<Paged<Task>>(`/tasks${toQueryString(query)}`);
}

export function getLeaderHome(business?: string) {
  return api<LeaderHome>(`/home/leader${toQueryString({ business })}`);
}

/** 리더 범위 안의 처리 기록을 최신순으로 */
export function getLeaderFeed(query: LeaderFeedQuery = {}) {
  return api<Paged<FeedItem>>(`/home/leader/feed${toQueryString(query)}`);
}
