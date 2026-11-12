import { api } from '@/lib/api/client';
import type { JobStarted } from '@/features/admin/ask';

export type DocumentUploadInput = {
  /** PDF (16MB 이하, 300쪽 이하). Spring 업로드 한도(20MB)보다 NLP 한도(16MB)가 작아 16MB가 실제 한도 */
  file: File;
  /** 문서 제목 (256자 이하) */
  title: string;
  /** 사업 이름. 공통 문서면 빈 문자열 */
  business: string;
};

/**
 * 문서 등록(관리자). NLP가 쪽별 텍스트를 뽑고 검색 색인에 넣는다. 응답은 `202 { job_id }`이고
 * 문서 ID(`doc-…`)는 NLP가 만든다 — 작업이 done이 된 뒤 지식 전체 조회에서 확인한다.
 * 현재는 올리기만 있고 끄기·제목 수정은 NLP에 추가가 필요하다(API 문서 07 끝 참고).
 */
export function uploadDocument(input: DocumentUploadInput) {
  const form = new FormData();
  form.append('file', input.file);
  form.append('title', input.title);
  form.append('business', input.business);
  return api<JobStarted>('/admin/documents', { method: 'POST', body: form });
}
