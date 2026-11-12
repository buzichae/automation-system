import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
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

/**
 * 적용은 과정 가져오기와 설정 가져오기(템플릿·목록·설정·의도·Q&A)가 함께 쓴다. 과정이 추가·변경되고 미완료 할 일이
 * 다시 계산될 뿐 아니라 설정·기준 정보·템플릿도 바뀔 수 있어서, 관리용 쿼리(['admin', …])와 기준 정보('master'),
 * 할 일 관련 쿼리를 모두 다시 불러온다. 설정(system)이 이 기능을 가져오므로 서로 순환하지 않게 접두사로 무효화한다.
 */
export function useApplyImport() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: applyImport,
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: ['admin'] }),
        queryClient.invalidateQueries({ queryKey: ['master'] }),
        queryClient.invalidateQueries({ queryKey: tasksKeys.all }),
      ]),
  });
}
