import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import { areas, businesses, currentUser, orgUnits } from '../data/db';
import type { Holiday } from '@/types/api';
import { fail } from './errors';

/** 개발용 휴무일. API = 공휴일(지울 수 없음), MANUAL = 회사 휴무일 */
const holidays: Holiday[] = [
  { id: 1, date: '2026-12-25', name: '기독탄신일', source: 'API' },
  { id: 2, date: '2027-01-01', name: '1월 1일', source: 'API' },
  { id: 3, date: '2027-02-06', name: '설날', source: 'API' },
  { id: 4, date: '2027-04-02', name: '회사 휴무일', source: 'MANUAL' },
];

const API = `${env.basePath}/api`;

function guarded<T>(items: T[]) {
  const me = currentUser();
  if (!me) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
  if (me.status === 'PENDING') return fail(403, 'ACCOUNT_PENDING', '승인 대기 중인 계정입니다.');
  return HttpResponse.json({ items });
}

export const masterHandlers = [
  http.get(`${API}/org-units`, () => guarded(orgUnits)),
  http.get(`${API}/businesses`, () => guarded(businesses)),
  http.get(`${API}/areas`, () => guarded(areas)),
  http.get(`${API}/holidays`, ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const year = new URL(request.url).searchParams.get('year') ?? '2026';
    return HttpResponse.json({ items: holidays.filter((h) => h.date.startsWith(year)) });
  }),
  http.get(`${API}/admin/holidays/impact`, ({ request }) => {
    const date = new URL(request.url).searchParams.get('date') ?? '';
    return HttpResponse.json({ date, holiday: holidays.some((h) => h.date === date), affectedTasks: 2 });
  }),
  http.post(`${API}/admin/holidays`, async ({ request }) => {
    const body = (await request.json()) as { date: string; name: string };
    if (holidays.some((h) => h.date === body.date)) return fail(409, 'HOLIDAY_DUPLICATE', '이미 등록된 날짜입니다.');
    const created: Holiday = { id: Math.max(...holidays.map((h) => h.id)) + 1, date: body.date, name: body.name, source: 'MANUAL' };
    holidays.push(created);
    return HttpResponse.json({ ...created, recalculatedTasks: 2 }, { status: 201 });
  }),
  http.delete(`${API}/admin/holidays/:id`, ({ params }) => {
    const index = holidays.findIndex((h) => h.id === Number(params.id));
    if (index < 0) return fail(404, 'NOT_FOUND', '휴무일을 찾을 수 없습니다.');
    if (holidays[index].source === 'API') return fail(403, 'HOLIDAY_READONLY', '공휴일은 지울 수 없습니다.');
    const [removed] = holidays.splice(index, 1);
    return HttpResponse.json({ id: removed.id, date: removed.date, recalculatedTasks: 2 });
  }),
];
