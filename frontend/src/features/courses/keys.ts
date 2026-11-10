import { tasksKeys } from '@/features/tasks';
import type { CourseChangeQuery, CoursesQuery, CourseTasksQuery } from './api';

/**
 * 과정 쿼리 키는 할 일 키(['tasks'])의 하위로 둔다.
 * 과정 진행률·과정별 할 일은 할 일을 완료·확인·취소하면 바뀌므로,
 * tasksKeys.all을 무효화하면 함께 다시 불러온다. (courses → tasks 한 방향 의존)
 */
const base = [...tasksKeys.all, 'courses'] as const;

export const coursesKeys = {
  all: base,
  list: (query: CoursesQuery) => [...base, 'list', query] as const,
  detail: (id: number) => [...base, 'detail', id] as const,
  tasks: (id: number, query: CourseTasksQuery) => [...base, 'detail', id, 'tasks', query] as const,
  changes: (id: number, query: CourseChangeQuery) => [...base, 'detail', id, 'changes', query] as const,
};
