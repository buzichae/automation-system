import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { tasksKeys } from '@/features/tasks';
import { createTemplate, getTemplates, previewTemplate, updateTemplate } from './api';
import type { TemplatePatch } from './api';
import { templatesKeys } from './keys';

/** business가 비어 있으면 요청하지 않는다 (서버가 사업을 필수로 요구) */
export function useTemplates(business: string) {
  return useQuery({
    queryKey: templatesKeys.list(business),
    queryFn: () => getTemplates(business),
    enabled: business !== '',
  });
}

/**
 * 등록은 끝나지 않은 과정에 할 일을 만들고, 수정은 미완료 할 일 마감을 다시 계산한다.
 * 그래서 템플릿 목록과 함께 할 일 쿼리(목록·홈·과정 진행률 포함)도 다시 불러온다.
 */
function useInvalidateTemplates() {
  const queryClient = useQueryClient();
  return () => {
    void queryClient.invalidateQueries({ queryKey: tasksKeys.all });
    return queryClient.invalidateQueries({ queryKey: templatesKeys.all });
  };
}

export function useCreateTemplate() {
  const invalidate = useInvalidateTemplates();
  return useMutation({ mutationFn: createTemplate, onSuccess: invalidate });
}

/** 수정은 미완료 할 일까지 다시 계산한다. 응답의 affected로 영향받은 건수를 안내할 수 있다 */
export function useUpdateTemplate() {
  const invalidate = useInvalidateTemplates();
  return useMutation({
    mutationFn: ({ id, patch }: { id: number; patch: TemplatePatch }) => updateTemplate(id, patch),
    onSuccess: invalidate,
  });
}

/** 저장하지 않는 계산이므로 캐시를 건드리지 않는다 */
export function usePreviewTemplate() {
  return useMutation({ mutationFn: previewTemplate });
}
