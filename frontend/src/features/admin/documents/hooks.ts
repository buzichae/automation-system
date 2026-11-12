import { useMutation } from '@tanstack/react-query';
import { uploadDocument } from './api';

/** 응답은 job_id뿐이므로 `useJob(job_id)`(admin/ask)로 검색 반영 상태를 따라간다 */
export function useUploadDocument() {
  return useMutation({ mutationFn: uploadDocument });
}
