import { useMutation, useQuery } from '@tanstack/react-query';
import { askQuestion, getExamples, reportNoAnswer, selectCandidate } from './api';
import type { SelectCandidateInput } from './api';
import { askKeys } from './keys';

/** 질문은 저장되는 요청이라 쿼리가 아니라 뮤테이션으로 보낸다. 결과 화면은 응답의 kind로 나눈다 */
export function useAskQuestion() {
  return useMutation({ mutationFn: askQuestion });
}

export function useSelectCandidate() {
  return useMutation({
    mutationFn: ({ logId, ...input }: { logId: number } & SelectCandidateInput) => selectCandidate(logId, input),
  });
}

export function useReportNoAnswer() {
  return useMutation({ mutationFn: reportNoAnswer });
}

/** 사업을 고르기 전(빈 문자열)에는 요청하지 않는다 */
export function useAskExamples(business: string) {
  return useQuery({
    queryKey: askKeys.examples(business),
    queryFn: () => getExamples(business),
    enabled: business !== '',
  });
}
