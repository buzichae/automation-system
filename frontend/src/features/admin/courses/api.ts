import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Course, CourseStatus, Paged } from '@/types/api';

export type AdminCoursesQuery = {
  business?: string;
  status?: CourseStatus;
  /** true: 담당자 미배정·없는 사용자 같은 경고가 있는 과정만 */
  warning?: boolean;
  /** 과정명·외부 키 검색 */
  q?: string;
  page?: number;
  /** 1~100 (서버 상한) */
  size?: number;
  /** 「필드,asc|desc」 형식 (기본 startDate,desc) */
  sort?: string;
  /** true: 보관된 과정만 */
  archived?: boolean;
};

/** 영역 이름 → 담당자 이메일들 (공동 담당 가능). 없는 이메일은 서버가 경고 후 미배정 처리 */
export type AssigneeEmails = Record<string, string[]>;

export type CourseInput = {
  /** 시스템 전체에서 유일 (최대 50자) */
  externalKey: string;
  /** 사업 이름 (ID 아님) */
  business: string;
  /** 최대 200자 */
  name: string;
  startDate: string;
  endDate: string;
  /** 0 이상 */
  capacity: number;
  /** 조직 단위 이름 (ID 아님) */
  orgUnit: string;
  assignees?: AssigneeEmails;
};

/**
 * 바뀐 것만 보낸다. 일정(startDate·endDate)은 관리자만, 담당자 배정은 리더도 가능하다.
 * assignees는 보낸 영역만 그 목록으로 통째로 바꾸고, 빈 배열이면 그 영역을 미배정으로 한다.
 */
export type CoursePatch = {
  startDate?: string;
  endDate?: string;
  assignees?: AssigneeEmails;
};

export type CourseCreated = { course: Course; createdTasks: number };

/** 일정을 바꾸지 않은 수정이면 건수는 모두 0 */
export type CourseUpdated = {
  course: Course;
  /** 마감을 다시 계산한 미완료 할 일 */
  recalculatedCount: number;
  /** 그대로 둔 완료 할 일 */
  keptDoneCount: number;
  /** 주기가 어긋나 새로 확인 필요가 된 완료 할 일 */
  needsAttentionCount: number;
};

export type ReschedulePreviewItem = {
  /** 새로 생길 할 일이면 null */
  taskId: number | null;
  name: string;
  /** 월 주기 할 일은 1부터, 그 외 0 */
  cycleNo: number;
  /** 지금 마감 (새로 생길 할 일이면 null) */
  beforeDueDate: string | null;
  /** 바뀐 뒤 마감 (필요 없어질 할 일이면 null) */
  afterDueDate: string | null;
  change: 'UPDATE' | 'CREATE' | 'OBSOLETE';
};

export type ReschedulePreview = {
  recalculated: ReschedulePreviewItem[];
  recalculatedCount: number;
  keptDoneCount: number;
  needsAttentionCount: number;
};

/** ARCHIVED: 처리 기록이 있어 보관(복원 가능) / DELETED: 기록이 없어 실제 삭제 */
export type CourseDeleted = { id: number; result: 'ARCHIVED' | 'DELETED' };

/** 과정 관리 목록 (관리자). 경고를 함께 반환한다 */
export function getAdminCourses(query: AdminCoursesQuery = {}) {
  return api<Paged<Course>>(`/admin/courses${toQueryString(query)}`);
}

export function createCourse(input: CourseInput) {
  return api<CourseCreated>('/admin/courses', { method: 'POST', body: JSON.stringify(input) });
}

export function updateCourse(id: number, patch: CoursePatch) {
  return api<CourseUpdated>(`/admin/courses/${id}`, { method: 'PATCH', body: JSON.stringify(patch) });
}

/** 일정을 바꾸면 마감이 어떻게 달라지는지 미리 계산한다. 저장하지 않는다 */
export function previewReschedule(id: number, input: { startDate: string; endDate: string }) {
  return api<ReschedulePreview>(`/admin/courses/${id}/reschedule-preview`, {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

/** 삭제 (명세 05, 질의응답 28번). 백엔드 구현 전이라 명세 기준 */
export function deleteCourse(id: number) {
  return api<CourseDeleted>(`/admin/courses/${id}`, { method: 'DELETE' });
}

/** 보관한 과정 복원 (명세 05). 백엔드 구현 전이라 명세 기준 */
export function restoreCourse(id: number) {
  return api<Course>(`/admin/courses/${id}/restore`, { method: 'POST' });
}
