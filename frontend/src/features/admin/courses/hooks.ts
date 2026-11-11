import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { tasksKeys } from '@/features/tasks';
import { createCourse, deleteCourse, getAdminCourses, previewReschedule, restoreCourse, updateCourse } from './api';
import type { AdminCoursesQuery, CoursePatch } from './api';
import { adminCoursesKeys } from './keys';

export function useAdminCourses(query: AdminCoursesQuery = {}) {
  return useQuery({
    queryKey: adminCoursesKeys.list(query),
    queryFn: () => getAdminCourses(query),
    placeholderData: keepPreviousData,
  });
}

/**
 * 과정을 등록·수정·삭제·복원하면 관리용 목록뿐 아니라 할 일, 조회용 과정 목록·상세도 바뀐다.
 * (과정 조회 쿼리 키는 tasksKeys.all 하위에 있어 함께 다시 불러온다)
 */
function useInvalidateCourses() {
  const queryClient = useQueryClient();
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: adminCoursesKeys.all }),
      queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
    ]);
}

/** 등록하면 템플릿대로 할 일이 만들어진다. 응답의 createdTasks로 건수를 안내할 수 있다 */
export function useCreateCourse() {
  const invalidate = useInvalidateCourses();
  return useMutation({ mutationFn: createCourse, onSuccess: invalidate });
}

/** 응답의 recalculatedCount·keptDoneCount·needsAttentionCount로 영향받은 할 일 수를 안내할 수 있다 */
export function useUpdateCourse() {
  const invalidate = useInvalidateCourses();
  return useMutation({
    mutationFn: ({ id, patch }: { id: number; patch: CoursePatch }) => updateCourse(id, patch),
    onSuccess: invalidate,
  });
}

/** 저장하지 않는 계산이므로 캐시를 건드리지 않는다 */
export function useReschedulePreview() {
  return useMutation({
    mutationFn: ({ id, startDate, endDate }: { id: number; startDate: string; endDate: string }) =>
      previewReschedule(id, { startDate, endDate }),
  });
}

export function useDeleteCourse() {
  const invalidate = useInvalidateCourses();
  return useMutation({ mutationFn: deleteCourse, onSuccess: invalidate });
}

export function useRestoreCourse() {
  const invalidate = useInvalidateCourses();
  return useMutation({ mutationFn: restoreCourse, onSuccess: invalidate });
}
