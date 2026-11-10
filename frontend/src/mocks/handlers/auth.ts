import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import { currentUser, endSession, nextUserId, startSession, users } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api`;

/** 시연용 공통 비밀번호 */
const MOCK_PASSWORD = 'test';
const ALLOWED_DOMAIN = '@example.com';

export const authHandlers = [
  http.post(`${API}/auth/login`, async ({ request }) => {
    const body = (await request.json()) as { email?: string; password?: string };
    const email = (body.email ?? '').trim().toLowerCase();

    if (body.password !== MOCK_PASSWORD) return fail(401, 'INVALID_CREDENTIALS', '이메일과 비밀번호가 일치하지 않습니다.');
    if (!email.endsWith(ALLOWED_DOMAIN)) return fail(403, 'DOMAIN_NOT_ALLOWED', '허용되지 않은 도메인입니다.');

    let found = users.find((u) => u.email === email);
    if (!found) {
      // 처음 보는 이메일 → 승인 대기 계정 생성
      found = { id: nextUserId(), email, name: email.split('@')[0], status: 'PENDING', orgUnit: null, areas: [], roles: [] };
      users.push(found);
    }
    if (found.status === 'INACTIVE') return fail(403, 'ACCOUNT_INACTIVE', '비활성화된 계정입니다.');

    startSession(email);
    return HttpResponse.json({ user: found });
  }),

  http.post(`${API}/auth/logout`, () => {
    endSession();
    return new HttpResponse(null, { status: 204 });
  }),

  http.get(`${API}/me`, () => {
    const me = currentUser();
    if (!me) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    return HttpResponse.json({ user: me });
  }),
];
