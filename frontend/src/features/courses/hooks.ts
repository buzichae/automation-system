import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { getCourse, getCourseChanges, getCourses, getCourseTasks } from './api';
import type { CourseChangeQuery, CoursesQuery, CourseTasksQuery } from './api';
import { coursesKeys } from './keys';

export function useCourses(query: CoursesQuery = {}) {
  return useQuery({
    queryKey: coursesKeys.list(query),
    queryFn: () => getCourses(query),
    placeholderData: keepPreviousData,
  });
}

/** 상세 화면 주소(/courses/:id)의 id가 숫자가 아니면 요청하지 않는다 */
export function useCourse(id: number | null) {
  return useQuery({
    queryKey: coursesKeys.detail(id ?? 0),
    queryFn: () => getCourse(id as number),
    enabled: id !== null,
  });
}

export function useCourseTasks(id: number | null, query: CourseTasksQuery = {}) {
  return useQuery({
    queryKey: coursesKeys.tasks(id ?? 0, query),
    queryFn: () => getCourseTasks(id as number, query),
    enabled: id !== null,
    placeholderData: keepPreviousData,
  });
}

export function useCourseChanges(id: number | null, query: CourseChangeQuery = {}) {
  return useQuery({
    queryKey: coursesKeys.changes(id ?? 0, query),
    queryFn: () => getCourseChanges(id as number, query),
    enabled: id !== null,
    placeholderData: keepPreviousData,
  });
}
