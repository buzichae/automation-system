import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { RoleAssignment, User, UserStatus } from '@/types/api';
import { areas, currentUser, nextUserId, orgUnits, users } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api/admin/users`;

type Approver = { me: User; isAdmin: boolean; leaderOrgUnits: string[] };

/** 로그인·승인 대기 여부·승인 권한(관리자/리더)을 한 번에 확인한다. 실패하면 응답을 돌려준다. */
function requireApprover(): Approver | Response {
  const me = currentUser();
  if (!me) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
  if (me.status === 'PENDING') return fail(403, 'ACCOUNT_PENDING', '승인 대기 중인 계정입니다.');
  const isAdmin = me.roles.some((r) => r.role === 'ADMIN');
  const leaderOrgUnits = me.roles
    .filter((r) => r.role === 'LEADER' && r.scopeType === 'ORG_UNIT' && r.scopeValue)
    .map((r) => r.scopeValue as string);
  if (!isAdmin && !me.roles.some((r) => r.role === 'LEADER')) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
  return { me, isAdmin, leaderOrgUnits };
}

function findPending(id: string) {
  const target = users.find((u) => u.id === Number(id));
  if (!target) return fail(404, 'NOT_FOUND', '사용자를 찾을 수 없습니다.');
  if (target.status !== 'PENDING') return fail(409, 'USER_NOT_PENDING', '승인 대기 상태가 아닙니다.');
  return target;
}

export const adminUserHandlers = [
  http.get(API, ({ request }) => {
    const approver = requireApprover();
    if (approver instanceof Response) return approver;

    const url = new URL(request.url);
    const status = url.searchParams.get('status') as UserStatus | null;
    const q = (url.searchParams.get('q') ?? '').trim().toLowerCase();
    const page = Number(url.searchParams.get('page') ?? 1);
    const size = Number(url.searchParams.get('size') ?? 20);

    if (!approver.isAdmin && status && status !== 'PENDING') {
      return fail(403, 'FORBIDDEN', '승인 대기 목록만 볼 수 있습니다.');
    }
    if (page < 1 || size < 1 || size > 100) return fail(400, 'VALIDATION_FAILED', '입력값 유효성 검증 실패');

    const filter = approver.isAdmin ? status : 'PENDING';
    const matched = users.filter(
      (u) => (!filter || u.status === filter) && (!q || u.name.toLowerCase().includes(q) || u.email.toLowerCase().includes(q)),
    );
    return HttpResponse.json({ items: matched.slice((page - 1) * size, page * size), page, size, total: matched.length });
  }),

  // 미리 등록(관리자 전용, 바로 활성). 서버와 같은 순서: 권한 → 이메일 중복(승인 대기면 USER_PENDING) → 값 검사
  http.post(API, async ({ request }) => {
    const approver = requireApprover();
    if (approver instanceof Response) return approver;
    if (!approver.isAdmin) return fail(403, 'FORBIDDEN', '관리자만 등록할 수 있습니다.');
    const body = (await request.json()) as { email?: string; name?: string; roles?: RoleAssignment[]; orgUnit?: string; areas?: string[] };
    const email = (body.email ?? '').trim().toLowerCase();
    if (!email.includes('@')) return fail(400, 'VALIDATION_FAILED', '이메일 형식이 아닙니다.');
    const existing = users.find((u) => u.email === email);
    if (existing) {
      return existing.status === 'PENDING'
        ? fail(409, 'USER_PENDING', '승인 대기 사용자는 승인·거절로 처리합니다.')
        : fail(409, 'EMAIL_DUPLICATE', '이미 등록된 이메일입니다.');
    }
    if (!body.name?.trim()) return fail(400, 'VALIDATION_FAILED', '이름을 입력해 주세요.');
    if (!body.roles?.length || !body.orgUnit || !orgUnits.some((o) => o.name === body.orgUnit)) {
      return fail(400, 'VALIDATION_FAILED', '입력값 유효성 검증 실패');
    }
    if ((body.areas ?? []).some((a) => !areas.some((x) => x.name === a))) {
      return fail(400, 'VALIDATION_FAILED', '존재하지 않는 영역입니다.');
    }
    const created: User = {
      id: nextUserId(),
      email,
      name: body.name.trim(),
      status: 'ACTIVE',
      orgUnit: body.orgUnit,
      areas: body.areas ?? [],
      roles: body.roles,
    };
    users.push(created);
    return HttpResponse.json({ user: created, linkedCourseCount: 0 }, { status: 201 });
  }),

  http.post(`${API}/:id/approve`, async ({ params, request }) => {
    const approver = requireApprover();
    if (approver instanceof Response) return approver;
    const target = findPending(String(params.id));
    if (target instanceof Response) return target;

    const body = (await request.json()) as { name?: string; roles?: RoleAssignment[]; orgUnit?: string; areas?: string[] };
    if (!body.name?.trim()) return fail(400, 'VALIDATION_FAILED', '이름을 입력해 주세요.');
    if (!body.roles?.length || !body.orgUnit || !orgUnits.some((o) => o.name === body.orgUnit)) {
      return fail(400, 'VALIDATION_FAILED', '입력값 유효성 검증 실패');
    }
    if ((body.areas ?? []).some((a) => !areas.some((x) => x.name === a))) {
      return fail(400, 'VALIDATION_FAILED', '존재하지 않는 영역입니다.');
    }
    if (!approver.isAdmin) {
      if (body.roles.some((r) => r.role === 'ADMIN')) return fail(403, 'ROLE_NOT_ALLOWED', '리더는 관리자 역할을 지정할 수 없습니다.');
      if (!approver.leaderOrgUnits.includes(body.orgUnit)) {
        return fail(403, 'OUT_OF_SCOPE', '자기 조직 단위 소속으로만 승인할 수 있습니다.');
      }
    }

    target.status = 'ACTIVE';
    target.name = body.name.trim();
    target.orgUnit = body.orgUnit;
    target.areas = body.areas ?? [];
    target.roles = body.roles;
    return HttpResponse.json({ user: target, linkedCourseCount: 2 });
  }),

  // 거절 사유 필수 (서버와 같이 비거나 공백뿐이면 400, 500자 초과도 400)
  http.post(`${API}/:id/reject`, async ({ params, request }) => {
    const approver = requireApprover();
    if (approver instanceof Response) return approver;
    const target = findPending(String(params.id));
    if (target instanceof Response) return target;
    const body = (await request.json().catch(() => ({}))) as { reason?: string };
    const reason = body.reason?.trim() ?? '';
    if (!reason) return fail(400, 'VALIDATION_FAILED', '거절 사유를 입력해 주세요.');
    if (reason.length > 500) return fail(400, 'VALIDATION_FAILED', '거절 사유는 500자까지 입력할 수 있습니다.');

    target.status = 'INACTIVE';
    return HttpResponse.json({ user: target });
  }),

  http.put(`${API}/:id/roles`, async ({ params, request }) => {
    const approver = requireApprover();
    if (approver instanceof Response) return approver;
    const target = users.find((u) => u.id === Number(params.id));
    if (!target) return fail(404, 'NOT_FOUND', '사용자를 찾을 수 없습니다.');

    const body = (await request.json()) as { roles?: RoleAssignment[] };
    if (!body.roles) return fail(400, 'VALIDATION_FAILED', '입력값 유효성 검증 실패');
    const removesLastAdmin =
      target.roles.some((r) => r.role === 'ADMIN') &&
      !body.roles.some((r) => r.role === 'ADMIN') &&
      users.filter((u) => u.roles.some((r) => r.role === 'ADMIN')).length === 1;
    if (removesLastAdmin) return fail(422, 'LAST_ADMIN', '마지막 관리자는 제거할 수 없습니다.');

    target.roles = body.roles;
    return HttpResponse.json({ user: target });
  }),

  // 이름·소속·상태 수정(관리자). 마지막 활성 관리자는 비활성화할 수 없다
  http.patch(`${API}/:id`, async ({ params, request }) => {
    const approver = requireApprover();
    if (approver instanceof Response) return approver;
    if (!approver.isAdmin) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
    const target = users.find((u) => u.id === Number(params.id));
    if (!target) return fail(404, 'NOT_FOUND', '사용자를 찾을 수 없습니다.');
    const body = (await request.json()) as { name?: string; orgUnit?: string; areas?: string[]; status?: 'ACTIVE' | 'INACTIVE' };
    const activeAdmins = users.filter((u) => u.status === 'ACTIVE' && u.roles.some((r) => r.role === 'ADMIN'));
    if (body.status === 'INACTIVE' && activeAdmins.length === 1 && activeAdmins[0].id === target.id) {
      return fail(422, 'LAST_ADMIN', '마지막 관리자는 비활성화할 수 없습니다.');
    }
    if (body.name !== undefined) target.name = body.name;
    if (body.orgUnit !== undefined) target.orgUnit = body.orgUnit;
    if (body.areas !== undefined) target.areas = body.areas;
    if (body.status !== undefined) target.status = body.status;
    return HttpResponse.json({ user: target });
  }),
];
