import { api } from '@/lib/api/client';

/**
 * 물어보기 지식 관리 API(API 문서 07, v4). 지식과 질문 기록의 원본은 NLP 서비스이고 Spring은 관리자인지 확인해
 * 같은 경로로 넘기는 프록시다. 그래서 필드 이름이 snake_case이고 오류 코드가 소문자(`forbidden` 등)다.
 *
 * - 등록·수정은 바로 반영되지 않고 `202 { job_id }`를 받는다. `getJob`이 `done`이 되면 검색에 반영된 것이다.
 * - 삭제 대신 `active: false`로 끈다. 같은 키로 다시 보내면 수정이고, 보낸 필드만 바뀐다.
 * - 화면에서는 「의도(intent)」를 「분류」라고 부른다. API 이름은 `intent` 그대로다.
 */

/** 분류가 가리키는 대상: QA(등록 답변) · DOC(문서 구절) · SCREEN(화면 안내) */
export type IntentTargetType = 'QA' | 'DOC' | 'SCREEN';

export type KnowledgeIntent = {
  intent_key: string;
  name: string;
  /** 사업 이름. 여러 개면 `;`로 잇고, 빈 문자열이면 공통(모든 사업) */
  business: string;
  target_type: IntentTargetType;
  /** QA면 대표 Q&A 키, DOC이면 문서 ID, SCREEN이면 화면 키 */
  target: string;
  /** QA일 때 연결된 Q&A 전부 */
  qa_keys: string[];
  active: boolean;
};

export type KnowledgeQa = {
  qa_key: string;
  question: string;
  answer: string;
  business: string;
  source_doc_id: string;
  source_page: number;
  active: boolean;
};

export type KnowledgeExample = { id: string; intent_key: string; example: string; active: boolean };

/** 문서. pages(쪽별 추출 텍스트)가 들어 있어 응답이 클 수 있다 */
export type KnowledgeDocument = {
  id: string;
  title: string;
  business: string;
  page_count: number;
  status: 'ready' | 'no_text';
  active: boolean;
  pages?: { page: number; text: string }[];
};

/**
 * 물어보기 기준값. 알려진 값 말고 후보 판정 기준값(qa_candidate_min_score 등)도 들어 있어 키를 열어 둔다.
 * screen_routes(화면 안내 경로)는 이 API로 바꿀 수 없다.
 */
export type AskSettings = {
  /** 분류를 확정하는 점수 */
  answer_threshold: number;
  /** 이보다 낮으면 답 없음 */
  no_answer_threshold: number;
  /** 1·2등 분류 점수 차이 최소값 */
  minimum_margin: number;
  qa_min_score: number;
  qa_min_margin: number;
  document_min_score: number;
  chunk_tokens: number;
  chunk_overlap: number;
  screen_routes: Record<string, unknown>;
  [key: string]: unknown;
};

/** 바꿀 값만 보낸다. 후보는 최대 3개로 고정이라 후보 수는 없다. 없는 항목을 보내면 400 */
export type AskSettingsPatch = Partial<Record<string, number>>;

/** 관리 화면에 필요한 분류·예시·Q&A·문서·기준값을 한 번에 준다. 목록의 검색·정렬·쪽 나누기는 화면에서 한다 */
export type Knowledge = {
  /** 지식 버전 */
  revision: number;
  intents: KnowledgeIntent[];
  qa: KnowledgeQa[];
  examples: KnowledgeExample[];
  documents: KnowledgeDocument[];
  settings: AskSettings;
};

/** 분류 등록·수정. intent_key가 없으면 새로 만들고, 있으면 그 분류를 고친다 */
export type IntentInput = {
  intent_key?: string;
  /** 새로 만들 때 필수, 300자 이하 */
  name?: string;
  business?: string;
  /** 새로 만들 때 필수 */
  target_type?: IntentTargetType;
  /** 새로 만들 때 필수 */
  target?: string;
  qa_keys?: string[];
  /** false면 끈다(삭제 대신) */
  active?: boolean;
};

/** 예시 질문 하나를 추가하거나 고친다. 여러 개를 한꺼번에 바꾸는 API는 없다 */
export type ExampleInput = {
  /** 없으면 새로 만든다 */
  id?: string;
  intent_key: string;
  /** 새로 만들 때 필수, 4000자 이하. 한 분류 안에서 같은 예시(공백·대소문자 무시)는 두 번 넣을 수 없다 */
  example?: string;
  active?: boolean;
};

/** Q&A 등록·수정. 근거 문서 없이 Q&A만 등록할 수는 없다 */
export type QaInput = {
  /** 없으면 새로 만든다(QA-…) */
  qa_key?: string;
  /** 새로 만들 때 필수, 4000자 이하 */
  question?: string;
  /** 새로 만들 때 필수, 50000자 이하 */
  answer?: string;
  business?: string;
  /** 새로 만들 때 필수 */
  source_doc_id?: string;
  /** 새로 만들 때 필수 (1~문서 쪽 수) */
  source_page?: number;
  /** 연결할 기존 QA 분류들 */
  intent_keys?: string[];
  /** 이 이름으로 새 분류를 만들고 연결한다 */
  new_intent_name?: string;
  /** 기본 true. 연결한 분류에 question을 예시로도 추가한다 */
  add_example?: boolean;
  active?: boolean;
};

/** 등록·수정 요청의 응답(202). 이 job_id로 반영 상태를 확인한다 */
export type JobStarted = { job_id: string };

/** queued 대기 · running 반영 중 · done 반영됨 · error 실패(기존 지식은 그대로) */
export type JobStatus = 'queued' | 'running' | 'done' | 'error';

/** 반영 작업 상태. 작업 기록은 NLP 메모리에만 있어서 NLP를 다시 시작하면 사라진다(404) */
export type Job = {
  id: string;
  status: JobStatus;
  message?: string;
  /** done일 때 반영된 지식 버전 */
  revision?: number;
  /** error일 때 */
  error?: { code: string; message: string };
};

/** 답 없음 질문 한 건 */
export type UnansweredQuestion = {
  id: number;
  business: string;
  /** 개인정보 패턴이 있으면 서버가 가려서 준다 */
  question: string;
  /** UTC 시각(예: 2026-11-12T01:23:45.678901Z). 화면에서 KST로 바꿔 보여 준다 */
  created_at: string;
  result: { kind: string; message?: string };
  /** 사용자가 「원하는 답 없음」을 눌렀는지 */
  reported_no_answer: boolean;
  resolved: boolean;
};

export function getKnowledge() {
  return api<Knowledge>('/admin/knowledge');
}

export function saveIntent(input: IntentInput) {
  return api<JobStarted>('/admin/intents', { method: 'POST', body: JSON.stringify(input) });
}

export function saveExample(input: ExampleInput) {
  return api<JobStarted>('/admin/examples', { method: 'POST', body: JSON.stringify(input) });
}

export function saveQa(input: QaInput) {
  return api<JobStarted>('/admin/qa', { method: 'POST', body: JSON.stringify(input) });
}

/** 화면은 done이나 error가 될 때까지 몇 초 간격으로 다시 부른다 */
export function getJob(jobId: string) {
  return api<Job>(`/admin/jobs/${encodeURIComponent(jobId)}`);
}

/** 처리하지 않은 질문 중 답을 못 찾았거나 사용자가 「원하는 답 없음」을 누른 것(최신순, 쪽 나누기 없음) */
export function getUnansweredQuestions() {
  return api<{ questions: UnansweredQuestion[] }>('/admin/questions');
}

/** 목록에서 내린다. Q&A·예시를 추가한 뒤나 무시할 때 부른다 */
export function resolveQuestion(id: number) {
  return api<{ ok: boolean }>(`/admin/questions/${id}/resolve`, { method: 'POST', body: JSON.stringify({}) });
}

/** 물어보기 기준값을 바꾼다(전체 사업 범위, 관리자). 경로는 Spring 설정 API와 겹치지 않게 ask-settings다 */
export function updateAskSettings(patch: AskSettingsPatch) {
  return api<JobStarted>('/admin/ask-settings', { method: 'PATCH', body: JSON.stringify(patch) });
}
