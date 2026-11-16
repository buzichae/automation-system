import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { Course, CourseAssignee } from '@/types/api';
import { currentUser, users } from '../data/db';
import { courses, tasks } from '../data/tasks';
import { fail } from './errors';

const API = `${env.basePath}/api`;

/** 보관된 과정 id. 새로고침하면 처음 상태로 돌아간다 */
const archivedIds = new Set<number>();

function paged<T>(items: T[]) {
  return HttpResponse.json({ items, page: 1, size: 100, total: items.length });
}

/** 이메일 목록 → 과정 담당자(없는 사용자는 exists false) */
function toAssignees(map: Record<string, string[]> = {}): Record<string, CourseAssignee[]> {
  return Object.fromEntries(
    Object.entries(map).map(([area, emails]) => [
      area,
      emails.map((email) => {
        const u = users.find((x) => x.email === email);
        return { email, name: u?.name ?? null, exists: !!u };
      }),
    ]),
  );
}

function requireAdmin() {
  const me = currentUser();
  if (!me) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
  if (!me.roles.some((r) => r.role === 'ADMIN')) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
  return null;
}

export const courseHandlers = [
  http.get(`${API}/courses`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    return paged(courses.filter((c) => !archivedIds.has(c.id)));
  }),

  http.get(`${API}/courses/:id/tasks`, ({ params, request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const statuses = new URL(request.url).searchParams.get('status')?.split(',');
    const matched = tasks
      .filter((t) => t.courseId === Number(params.id))
      .filter((t) => !statuses || statuses.includes(t.status))
      .sort((a, b) => (a.dueDate ?? '9999').localeCompare(b.dueDate ?? '9999'));
    return paged(matched);
  }),

  http.get(`${API}/admin/courses`, ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const archived = new URL(request.url).searchParams.get('archived') === 'true';
    return paged(courses.filter((c) => archivedIds.has(c.id) === archived));
  }),

  // 처리 기록(완료한 할 일)이 있으면 보관, 없으면 실제 삭제
  http.delete(`${API}/admin/courses/:id`, ({ params }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const id = Number(params.id);
    const index = courses.findIndex((c) => c.id === id);
    if (index < 0 || archivedIds.has(id)) return fail(404, 'NOT_FOUND', '과정을 찾을 수 없습니다.');
    if (tasks.some((t) => t.courseId === id && t.isDone)) {
      archivedIds.add(id);
      return HttpResponse.json({ id, result: 'ARCHIVED' });
    }
    courses.splice(index, 1);
    return HttpResponse.json({ id, result: 'DELETED' });
  }),

  http.post(`${API}/admin/courses/:id/restore`, ({ params }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const id = Number(params.id);
    const course = courses.find((c) => c.id === id);
    if (!course || !archivedIds.has(id)) return fail(404, 'NOT_FOUND', '보관된 과정을 찾을 수 없습니다.');
    archivedIds.delete(id);
    return HttpResponse.json(course);
  }),

  http.post(`${API}/admin/courses`, async ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const body = (await request.json()) as {
      externalKey: string; business: string; name: string; startDate: string; endDate: string;
      capacity: number; orgUnit: string; assignees?: Record<string, string[]>;
    };
    const same = courses.find((c) => c.externalKey === body.externalKey);
    if (same) {
      return archivedIds.has(same.id)
        ? fail(409, 'EXTERNAL_KEY_ARCHIVED', '보관된 과정의 외부 키입니다. 먼저 복원하세요.')
        : fail(409, 'EXTERNAL_KEY_DUPLICATE', '이미 있는 외부 키입니다.');
    }
    const days = (Date.parse(body.endDate) - Date.parse(body.startDate)) / 86400000 + 1;
    const course: Course = {
      id: Math.max(0, ...courses.map((c) => c.id)) + 1,
      externalKey: body.externalKey,
      business: body.business,
      name: body.name,
      startDate: body.startDate,
      endDate: body.endDate,
      capacity: body.capacity,
      lengthType: days >= 180 ? 'LONG' : 'SHORT',
      orgUnit: body.orgUnit,
      status: 'UPCOMING',
      progress: 0,
      assignees: toAssignees(body.assignees),
      warnings: [],
    };
    courses.push(course);
    return HttpResponse.json({ course, createdTasks: 12 }, { status: 201 });
  }),

  http.post(`${API}/admin/courses/:id/reschedule-preview`, () => {
    const denied = requireAdmin();
    if (denied) return denied;
    return HttpResponse.json({ recalculated: [], recalculatedCount: 3, keptDoneCount: 2, needsAttentionCount: 1 });
  }),

  http.patch(`${API}/admin/courses/:id`, async ({ params, request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const course = courses.find((c) => c.id === Number(params.id));
    if (!course || archivedIds.has(course.id)) return fail(404, 'NOT_FOUND', '과정을 찾을 수 없습니다.');
    const body = (await request.json()) as { startDate?: string; endDate?: string; assignees?: Record<string, string[]> };
    const rescheduled = !!(body.startDate || body.endDate);
    if (body.startDate) course.startDate = body.startDate;
    if (body.endDate) course.endDate = body.endDate;
    if (body.assignees) course.assignees = { ...course.assignees, ...toAssignees(body.assignees) };
    return HttpResponse.json({
      course,
      recalculatedCount: rescheduled ? 3 : 0,
      keptDoneCount: rescheduled ? 2 : 0,
      needsAttentionCount: rescheduled ? 1 : 0,
    });
  }),
];
