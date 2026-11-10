import { tasksKeys } from '@/features/tasks';
import type { LeaderFeedQuery, LeaderTasksQuery } from './api';

/**
 * 리더 쿼리 키는 할 일 키(['tasks'])의 하위로 둔다.
 * 완료·확인·취소 뒤 tasksKeys.all을 무효화하면 리더 홈·목록·피드도 함께 다시 불러온다.
 */
export const leaderKeys = {
  tasks: (query: LeaderTasksQuery) => [...tasksKeys.all, 'leader', 'tasks', query] as const,
  home: (business?: string) => [...tasksKeys.all, 'leader', 'home', business ?? null] as const,
  feed: (query: LeaderFeedQuery) => [...tasksKeys.all, 'leader', 'feed', query] as const,
};
