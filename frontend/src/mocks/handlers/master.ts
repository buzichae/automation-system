import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import { areas, currentUser, orgUnits } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api`;

function guarded<T>(items: T[]) {
  const me = currentUser();
  if (!me) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
  if (me.status === 'PENDING') return fail(403, 'ACCOUNT_PENDING', '승인 대기 중인 계정입니다.');
  return HttpResponse.json({ items });
}

export const masterHandlers = [
  http.get(`${API}/org-units`, () => guarded(orgUnits)),
  http.get(`${API}/areas`, () => guarded(areas)),
];
