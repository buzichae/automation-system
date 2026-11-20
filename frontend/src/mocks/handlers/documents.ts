import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { AskSettings, IntentInput, Job, Knowledge, KnowledgeExample, KnowledgeIntent, KnowledgeQa, UnansweredQuestion } from '@/features/admin/ask';
import type { PortalDocument } from '@/features/documents';
import { currentUser } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api`;

/** 개발용 가짜 문서. business가 빈 문자열이면 공통 문서 */
const documents: PortalDocument[] = [
  { id: 'doc-1', title: '예시 문서 1', business: '', page_count: 12, status: 'ready' },
  { id: 'doc-2', title: '예시 문서 2', business: '', page_count: 4, status: 'ready' },
  { id: 'doc-3', title: '예시 문서 3', business: '사업 1', page_count: 8, status: 'no_text' },
  { id: 'doc-4', title: '예시 문서 4', business: '사업 2', page_count: 3, status: 'ready' },
];

/** 개발용 가짜 의도·예시·답 없음 질문 */
const intents: KnowledgeIntent[] = [1, 2, 3].map((n) => ({
  intent_key: `intent-${n}`, name: `의도 ${n}`, business: n === 3 ? '사업 1;사업 2' : '', target_type: 'QA', target: `QA-0${n}`, qa_keys: [`QA-0${n}`], active: true,
}));
const qa: KnowledgeQa[] = [1, 2, 3].map((n) => ({
  qa_key: `QA-0${n}`, question: `예시 Q&A 질문 ${n}`, answer: `예시 답변 ${n}`, business: '', source_doc_id: 'doc-1', source_page: n, active: true,
}));
const examples: KnowledgeExample[] = [
  { id: 'ex-1', intent_key: 'intent-1', example: '예시 질문 1', active: true },
  { id: 'ex-2', intent_key: 'intent-1', example: '예시 질문 2', active: true },
];
const questions: UnansweredQuestion[] = [1, 2].map((n) => ({
  id: n, business: '사업 1', question: `답을 못 찾은 질문 ${n}`, created_at: '2026-11-12T01:23:45Z',
  result: { kind: 'no_answer' }, reported_no_answer: n === 2, resolved: false,
}));

const settings: AskSettings = {
  answer_threshold: 0.92, no_answer_threshold: 0.88, minimum_margin: 0.05, qa_min_score: 0.5, qa_min_margin: 0.05,
  document_min_score: 0.3, chunk_tokens: 200, chunk_overlap: 40, screen_routes: { my_tasks: '/my-tasks' },
};

/** 반영 작업: 한 번 조회하면 running, 두 번째부터 done(그때 apply로 지식에 넣는다) */
const jobs = new Map<string, { polls: number; apply: () => void }>();
let nextJob = 1;

function startJob(apply: () => void) {
  const id = `job-${nextJob++}`;
  jobs.set(id, { polls: 0, apply });
  return HttpResponse.json({ job_id: id }, { status: 202 });
}

function isAdmin() {
  return (currentUser()?.roles ?? []).some((r) => r.role === 'ADMIN');
}

/** 문서 API는 NLP 서비스 형식이라 오류 코드가 소문자다 */
export const documentHandlers = [
  http.get(`${API}/documents`, ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const business = new URL(request.url).searchParams.get('business');
    if (!business) return fail(400, 'invalid_request', '사업을 골라 주세요.');
    return HttpResponse.json({ documents: documents.filter((d) => d.business === '' || d.business === business) });
  }),

  http.get(`${API}/admin/knowledge`, () => {
    if (!isAdmin()) return fail(403, 'forbidden', '관리자만 쓸 수 있습니다.');
    const body: Knowledge = {
      revision: 1,
      intents,
      qa,
      examples,
      documents: documents.map((d) => ({ ...d, active: true })),
      settings: { ...settings },
    };
    return HttpResponse.json(body);
  }),

  http.post(`${API}/admin/documents`, async ({ request }) => {
    if (!isAdmin()) return fail(403, 'forbidden', '관리자만 쓸 수 있습니다.');
    const form = await request.formData();
    const doc: PortalDocument = { id: `doc-${documents.length + 1}`, title: String(form.get('title') ?? ''), business: String(form.get('business') ?? ''), page_count: 1, status: 'ready' };
    return startJob(() => documents.push(doc));
  }),

  http.get(`${API}/admin/jobs/:jobId`, ({ params }) => {
    const id = String(params.jobId);
    const job = jobs.get(id);
    if (!job) return fail(404, 'not_found', '작업을 찾을 수 없습니다.');
    job.polls += 1;
    if (job.polls === 2) job.apply();
    const body: Job = job.polls >= 2 ? { id, status: 'done', revision: 2 } : { id, status: 'running' };
    return HttpResponse.json(body);
  }),

  http.post(`${API}/admin/intents`, async ({ request }) => {
    if (!isAdmin()) return fail(403, 'forbidden', '관리자만 쓸 수 있습니다.');
    const body = (await request.json()) as IntentInput;
    if (!body.name || !body.target_type || !body.target) return fail(400, 'invalid_request', '요청을 확인해 주세요.');
    const intent: KnowledgeIntent = {
      intent_key: `intent-${intents.length + 1}`, name: body.name, business: body.business ?? '', target_type: body.target_type,
      target: body.target, qa_keys: body.qa_keys ?? [], active: true,
    };
    return startJob(() => intents.push(intent));
  }),

  http.patch(`${API}/admin/ask-settings`, async ({ request }) => {
    if (!isAdmin()) return fail(403, 'forbidden', '설정 변경 권한이 없습니다.');
    const body = (await request.json()) as Record<string, number>;
    if (Object.keys(body).some((k) => !(k in settings) || k === 'screen_routes')) return fail(400, 'invalid_request', '요청을 확인해 주세요.');
    return startJob(() => Object.assign(settings, body));
  }),

  http.post(`${API}/admin/examples`, async ({ request }) => {
    if (!isAdmin()) return fail(403, 'forbidden', '관리자만 쓸 수 있습니다.');
    const body = (await request.json()) as { intent_key: string; example: string };
    if (examples.some((e) => e.intent_key === body.intent_key && e.example.trim() === body.example.trim())) {
      return fail(409, 'duplicate_example', '이미 있는 예시 질문입니다.');
    }
    return startJob(() => examples.push({ id: `ex-${examples.length + 1}`, intent_key: body.intent_key, example: body.example, active: true }));
  }),

  http.get(`${API}/admin/questions`, () => {
    if (!isAdmin()) return fail(403, 'forbidden', '관리자만 쓸 수 있습니다.');
    return HttpResponse.json({ questions: questions.filter((q) => !q.resolved) });
  }),

  http.post(`${API}/admin/questions/:id/resolve`, ({ params }) => {
    if (!isAdmin()) return fail(403, 'forbidden', '관리자만 쓸 수 있습니다.');
    const q = questions.find((x) => x.id === Number(params.id));
    if (!q) return fail(404, 'not_found', '질문을 찾을 수 없습니다.');
    q.resolved = true;
    return HttpResponse.json({ ok: true });
  }),
];
