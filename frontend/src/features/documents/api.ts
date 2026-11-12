import { api } from '@/lib/api/client';
import { env } from '@/config/env';
import { toQueryString } from '@/lib/api/query-string';

/**
 * 문서 API도 NLP 서비스 구현 그대로(snake_case)다. 문서 ID는 숫자가 아니라 문자열(`doc-…`)이고,
 * 모든 요청에 사업 이름(`business`)이 필요하다.
 */

/** ready: 텍스트 추출됨 / no_text: 스캔본 등 텍스트가 없어 열람만 가능 */
export type DocumentStatus = 'ready' | 'no_text';

/** 문서 한 건. business가 빈 문자열이면 공통 문서 (DOM의 Document와 이름이 겹치지 않게 Portal을 붙인다) */
export type PortalDocument = {
  id: string;
  title: string;
  business: string;
  page_count: number;
  status: DocumentStatus;
};

/** 문서 한 쪽에서 추출한 텍스트(근거 구절을 텍스트로 보여 줄 때) */
export type DocumentPage = {
  document_id: string;
  title: string;
  page: number;
  page_count: number;
  text: string;
  status: DocumentStatus;
};

/** 사업에서 볼 수 있는 문서 목록. 페이지 나누기·검색은 없다(화면에서 한다) */
export function getDocuments(business: string) {
  return api<{ documents: PortalDocument[] }>(`/documents${toQueryString({ business })}`);
}

/** 쪽 번호는 1부터 */
export function getDocumentPage(id: string, page: number, business: string) {
  return api<DocumentPage>(`/documents/${encodeURIComponent(id)}/pages/${page}${toQueryString({ business })}`);
}

/**
 * PDF를 사이트 안 뷰어(iframe)로 열 때 쓰는 주소. 인증 쿠키로 같은 출처에서만 열리고(SAMEORIGIN),
 * `Range` 요청을 서버가 처리하므로 fetch로 내려받지 않고 주소만 만들어 `<iframe src>`에 넣는다.
 * 특정 쪽으로 열려면 `page`를 준다(#page=N).
 */
export function documentFileUrl(id: string, business: string, page?: number) {
  const hash = page !== undefined ? `#page=${Math.max(1, page)}` : '';
  return `${env.basePath}/api/documents/${encodeURIComponent(id)}/file${toQueryString({ business })}${hash}`;
}
