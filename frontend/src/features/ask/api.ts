import { api } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';

/**
 * 물어보기 API는 NLP 서비스 구현 그대로(Spring이 로그인·권한만 확인해 넘기는 프록시, API 문서 v4)라서
 * 필드 이름이 snake_case이고 오류 코드가 소문자(`forbidden` 등)다. 다른 API와 달리 이름을 바꾸지 않고 그대로 쓴다.
 *
 * `business`는 **사업 이름**이며 필수다(전체 사업이 아니라 하나를 골라야 한다).
 */

/** auto: 분류 → 답변(기본) / documents: 문서 구절에서만 찾기 */
export type AskMode = 'auto' | 'documents';

export type AskInput = {
  example_id?: string;
  /** 2000자 이하 */
  question: string;
  business: string;
  mode?: AskMode;
};

/** 답변의 근거. 문서 구절 답변이면 quote에 찾은 구절이 들어 있다 */
export type AskSource = {
  document_id: string;
  title: string;
  page: number;
  /** `/api/documents/{id}/file#page=N` — business가 빠져 있어 파일을 열 때는 `documentFileUrl`로 다시 만든다 */
  url: string;
  quote?: string;
};

export type AskAnswer = {
  title: string;
  text: string;
  qa_key?: string;
  /** registered_qa: 등록 답변 / document_quote: 문서 구절 */
  mode: 'registered_qa' | 'document_quote';
  sources: AskSource[];
};

/** 확실하지 않아 제시하는 후보(최대 3개). 고르면 `selectCandidate`에 intent_key(와 qa_key)를 보낸다 */
export type AskCandidate = {
  label: string;
  intent_key: string;
  qa_key?: string | null;
  score: number;
};

/** 화면 안내. 경로가 아직 등록되지 않았으면 path가 null, available이 false */
export type AskScreen = { label: string; path: string | null; available: boolean };

/** 처리 단계 한 줄(화면에 보여 줄 수 있다) */
export type AskTraceStep = { title: string; detail: string; status: string };

type AskResultBase = {
  question: string;
  /** 화면에 그대로 보여 줄 안내 문장 */
  message: string;
  trace: AskTraceStep[];
  elapsed_ms: number;
  /** 지식 버전 */
  revision: number;
  /** 항상 false — 생성형 답변이 아니다 */
  answer_generated: false;
  /** 질문 기록 번호. 개인정보 경고(privacy_warning)면 null(질문 원문을 저장하지 않음) */
  log_id: number | null;
};

/** kind에 따라 채워지는 필드가 다르다 */
export type AskResult =
  | (AskResultBase & { kind: 'answer'; answer: AskAnswer })
  | (AskResultBase & { kind: 'candidates'; candidates: AskCandidate[] })
  | (AskResultBase & { kind: 'screen'; screen: AskScreen })
  | (AskResultBase & { kind: 'no_answer' })
  /** 개인정보 패턴이 있어 검색하지 않았다. message를 경고로 보여 준다 */
  | (AskResultBase & { kind: 'privacy_warning' });

export type SelectCandidateInput = {
  /** 고른 후보의 intent_key */
  intent_key: string;
  /** 후보에 qa_key가 있었으면 그대로 보낸다 */
  qa_key?: string | null;
};

export type AskExample = { label: string; question: string; example_id?: string };

export function askQuestion(input: AskInput) {
  return api<AskResult>('/ask', { method: 'POST', body: JSON.stringify(input) });
}

/** 후보를 골라 다시 답을 받는다(본인 질문만). 응답 kind는 answer · screen · no_answer 중 하나 */
export function selectCandidate(logId: number, input: SelectCandidateInput) {
  return api<AskResult>(`/ask/${logId}/select`, { method: 'POST', body: JSON.stringify(input) });
}

/** 받은 답이 원하는 답이 아니라고 표시한다. 관리자의 답 없음 질문 목록에 올라간다 */
export function reportNoAnswer(logId: number) {
  return api<{ ok: boolean }>(`/ask/${logId}/no-answer`, { method: 'POST', body: JSON.stringify({}) });
}

/** 물어보기 화면에 보여 줄 예시 질문(최대 100개) */
export function getExamples(business: string) {
  return api<{ examples: AskExample[] }>(`/examples${toQueryString({ business })}`);
}
