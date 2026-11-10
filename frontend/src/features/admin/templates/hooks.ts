import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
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

function useInvalidateTemplates() {
  const queryClient = useQueryClient();
  return () => queryClient.invalidateQueries({ queryKey: templatesKeys.all });
}

export function useCreateTemplate() {
  const invalidate = useInvalidateTemplates();
  return useMutation({ mutationFn: createTemplate, onSuccess: invalidate });
}

/**
 * 수정은 미완료 할 일까지 다시 계산한다. 응답의 affected로 영향받은 건수를 안내할 수 있다.
 * 할 일·과정 쿼리가 생기면 여기서 함께 무효화한다.
 */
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
