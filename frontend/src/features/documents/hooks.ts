import { useQuery } from '@tanstack/react-query';
import { getDocumentPage, getDocuments } from './api';
import { documentsKeys } from './keys';

/** 사업을 고르기 전(빈 문자열)에는 요청하지 않는다 */
export function useDocuments(business: string) {
  return useQuery({
    queryKey: documentsKeys.list(business),
    queryFn: () => getDocuments(business),
    enabled: business !== '',
  });
}

export function useDocumentPage(id: string | null, page: number, business: string) {
  return useQuery({
    queryKey: documentsKeys.page(id ?? '', page, business),
    queryFn: () => getDocumentPage(id as string, page, business),
    enabled: id !== null && business !== '' && page >= 1,
  });
}
