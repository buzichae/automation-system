import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { AskResult } from '@/features/ask';
import { currentUser } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api`;

let nextLogId = 1;

/** 물어보기 응답 흉내: 「후보」가 들어가면 후보, 「없음」이면 답 없음, 그 밖에는 문서 근거가 붙은 답 */
function reply(question: string): AskResult {
  const base = { question, trace: [], elapsed_ms: 12, revision: 1, answer_generated: false as const, log_id: nextLogId++ };
  if (question.includes('후보')) {
    return {
      ...base,
      kind: 'candidates',
      message: '어떤 내용을 찾으세요?',
      candidates: [
        { label: '후보 질문 1', intent_key: 'intent-1', qa_key: 'qa-1', score: 0.6 },
        { label: '후보 질문 2', intent_key: 'intent-2', qa_key: null, score: 0.5 },
      ],
    };
  }
  if (question.includes('없음')) {
    return { ...base, kind: 'no_answer', message: '등록된 답을 찾지 못했어요.' };
  }
  return {
    ...base,
    kind: 'answer',
    message: '',
    answer: {
      title: '예시 답변',
      text: `「${question}」에 대한 예시 답변입니다.`,
      mode: 'document_quote',
      sources: [{ document_id: 'doc-1', title: '예시 문서', page: 3, url: '/api/documents/doc-1/file#page=3' }],
    },
  };
}

export const askHandlers = [
  http.post(`${API}/ask`, async ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const body = (await request.json()) as { question: string };
    return HttpResponse.json(reply(body.question));
  }),
  http.post(`${API}/ask/:logId/select`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    return HttpResponse.json(reply('선택한 질문'));
  }),
  http.post(`${API}/ask/:logId/no-answer`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    return HttpResponse.json({ ok: true });
  }),
  /** 예시 질문: 화면은 앞의 4개만 보이므로 그보다 많이 준다 */
  http.get(`${API}/examples`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    return HttpResponse.json({
      examples: Array.from({ length: 6 }, (_, i) => ({ label: `예시 질문 ${i + 1}`, question: `예시 질문 ${i + 1}` })),
    });
  }),
];
