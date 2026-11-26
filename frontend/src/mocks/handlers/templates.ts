import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { Template, TemplateInput, TemplatePatch } from '@/features/admin/templates';
import { currentUser } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api`;

function template(id: number, name: string, stage: string, area: string, baseDate: Template['baseDate'], extra: Partial<Template> = {}): Template {
  return {
    id,
    templateKey: `T1-0${id}`,
    business: '사업 1',
    name,
    stage,
    area,
    tags: [],
    baseDate,
    offsets: baseDate === 'ALWAYS' ? null : { default: -42, long: -56, short: -35 },
    performer: null,
    system: null,
    documentId: null,
    needsReview: baseDate !== 'ALWAYS',
    active: true,
    ...extra,
  };
}

/** 개발용 가짜 템플릿(사업 1). 새로고침하면 처음 상태로 돌아간다 */
const templates: Template[] = [
  template(1, '템플릿 항목 1', '준비', '영역 1', 'START_DATE'),
  template(2, '템플릿 항목 2', '진행', '영역 2', 'START_DATE', { offsets: { default: -7, long: null, short: null }, needsReview: false }),
  template(3, '템플릿 항목 3', '종료', '영역 1', 'MONTHLY_CYCLE_END'),
  template(4, '템플릿 항목 4', '사후', '영역 1', 'END_DATE', { active: false }),
  template(5, '템플릿 항목 5', '상시', '영역 3', 'ALWAYS'),
];

export const templateHandlers = [
  http.get(`${API}/admin/templates`, ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const business = new URL(request.url).searchParams.get('business');
    if (!business) return fail(400, 'VALIDATION_FAILED', '사업을 골라 주세요.');
    return HttpResponse.json({ items: templates.filter((t) => t.business === business) });
  }),

  // 등록: 같은 사업에 같은 키가 있으면 409 (서버와 같은 코드). 할 일 생성은 목에서 흉내 내지 않는다
  http.post(`${API}/admin/templates`, async ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const input = (await request.json()) as TemplateInput;
    if (templates.some((t) => t.business === input.business && t.templateKey === input.templateKey)) {
      return fail(409, 'KEY_DUPLICATE', '같은 사업에 이미 있는 템플릿 키입니다.');
    }
    const created: Template = {
      id: Math.max(0, ...templates.map((t) => t.id)) + 1,
      templateKey: input.templateKey,
      business: input.business,
      name: input.name,
      stage: input.stage,
      area: input.area,
      tags: input.tags ?? [],
      baseDate: input.baseDate,
      offsets: input.baseDate === 'ALWAYS' ? null : { default: null, long: null, short: null, ...input.offsets },
      performer: input.performer ?? null,
      system: input.system ?? null,
      documentId: input.documentId ?? null,
      needsReview: input.needsReview ?? false,
      active: true,
    };
    templates.push(created);
    return HttpResponse.json(created, { status: 201 });
  }),

  http.patch(`${API}/admin/templates/:id`, async ({ params, request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const target = templates.find((t) => t.id === Number(params.id));
    if (!target) return fail(404, 'NOT_FOUND', '템플릿을 찾을 수 없습니다.');
    const patch = (await request.json()) as TemplatePatch;
    if (patch.offsets) target.offsets = { default: null, long: null, short: null, ...patch.offsets };
    if (patch.needsReview !== undefined) target.needsReview = patch.needsReview;
    // 사용 여부: 목은 할 일을 실제로 정리·생성하지 않고 응답 건수만 흉내 낸다
    if (patch.active !== undefined) target.active = patch.active;
    return HttpResponse.json({ ...target, affected: { recalculatedCount: 4, needsAttentionCount: 1 } });
  }),
];
