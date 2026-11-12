import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Course, CourseStatus, Paged, Person, Task, TaskStatus } from '@/types/api';

export type CoursesQuery = {
  business?: string;
  status?: CourseStatus;
  /** 조직 단위 이름 */
  orgUnit?: string;
  /** 과정명·외부 키 검색 */
  q?: string;
  page?: number;
  size?: number;
  /** 예: startDate,desc (기본) */
  sort?: string;
};

export type CourseTasksQuery = {
  /** 업무 단계 이름 (서버 문자열 그대로) */
  stage?: string;
  status?: TaskStatus[];
  page?: number;
  /** 기본 100. 단계별 묶음은 프론트가 한다 */
  size?: number;
  sort?: string;
};

export type CourseChangeQuery = { page?: number; size?: number };

/** 시작일·종료일 변경 이력 한 건 */
export type CourseChange = {
  id: number;
  at: string;
  /** 바꾼 사람. CSV 가져오기는 적용한 관리자, 기록에 사람이 없으면 null */
  actor: Person | null;
  changes: { field: string; before: string | null; after: string | null }[];
  /** 마감을 다시 계산한 미완료 할 일 수 */
  recalculatedTasks: number;
  /** 그대로 둔 완료 할 일 수 */
  keptDoneTasks: number;
};

/** 볼 수 있는 과정 목록. 폐쇄된 조직의 과정은 담당자에게 보이지 않는다 */
export function getCourses(query: CoursesQuery = {}) {
  return api<Paged<Course>>(`/courses${toQueryString(query)}`);
}

export function getCourse(id: number) {
  return api<Course>(`/courses/${id}`);
}

/** 과정의 할 일. 담당자는 다른 영역 열람이 허용된 경우가 아니면 자기 영역 할 일만 받는다 */
export function getCourseTasks(id: number, query: CourseTasksQuery = {}) {
  return api<Paged<Task>>(`/courses/${id}/tasks${toQueryString(query)}`);
}

export function getCourseChanges(id: number, query: CourseChangeQuery = {}) {
  return api<Paged<CourseChange>>(`/courses/${id}/changes${toQueryString(query)}`);
}
