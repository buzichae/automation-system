import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { adminCoursesKeys } from '@/features/admin/courses';
import { tasksKeys } from '@/features/tasks';
import { applyImport, downloadCourseImportTemplate, getImports, previewCourseImport } from './api';
import type { ImportsQuery } from './api';
import { importsKeys } from './keys';

export function useImports(query: ImportsQuery = {}) {
  return useQuery({
    queryKey: importsKeys.list(query),
    queryFn: () => getImports(query),
    placeholderData: keepPreviousData,
  });
}

/** 사용자가 버튼을 눌렀을 때만 받는 파일이라 쿼리가 아니라 뮤테이션으로 둔다 */
export function useDownloadImportTemplate() {
  return useMutation({ mutationFn: downloadCourseImportTemplate });
}

/** 저장은 하지 않지만 서버가 미리보기 작업(PREVIEW)을 기록으로 남기므로 가져오기 기록은 다시 불러온다 */
export function usePreviewCourseImport() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: previewCourseImport,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: importsKeys.all }),
  });
}

/** 적용하면 과정이 추가·변경되고 미완료 할 일이 다시 계산되므로 관련 쿼리를 모두 다시 불러온다 */
export function useApplyImport() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: applyImport,
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: importsKeys.all }),
        queryClient.invalidateQueries({ queryKey: adminCoursesKeys.all }),
        queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
      ]),
  });
}
