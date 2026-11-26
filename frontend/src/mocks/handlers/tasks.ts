import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { FeedItem, LeaderHome } from '@/features/leader';
import type { AssigneeHome, BulkReviewResult } from '@/features/tasks';
import type { Task, TaskDetail, TaskLog, TaskLogAction } from '@/types/api';
import { currentUser } from '../data/db';
import { courses, tasks } from '../data/tasks';
import { fail } from './errors';

const API = `${env.basePath}/api`;

/** 할 일 id → 처리 기록 */
const logs = new Map<number, TaskLog[]>();
let nextLogId = 1;

function countBy(status: string) {
  return tasks.filter((t) => t.status === status).length;
}

function addLog(taskId: number, action: TaskLogAction, memo: string | null) {
  const me = currentUser();
  const log: TaskLog = {
    id: nextLogId++,
    action,
    actor: { email: me?.email ?? '', name: me?.name ?? null },
    actorRole: 'ASSIGNEE',
    onBehalfOf: null,
    // 서버처럼 KST 시각 문자열로 만든다 (toISOString은 UTC라 9시간 당긴다)
    at: `${new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19)}+09:00`,
    memo,
  };
  logs.set(taskId, [...(logs.get(taskId) ?? []), log]);
}

/** 리더 홈 처리 기록: 이번 세션에 남긴 기록(최신순) 뒤에 예시 기록을 붙인다 */
function feedItems(): FeedItem[] {
  const recent = [...logs.entries()].flatMap(([taskId, list]) => {
    const task = tasks.find((t) => t.id === taskId);
    return list.map((log) => ({
      logId: log.id,
      at: log.at,
      action: log.action,
      actor: log.actor,
      actorRole: log.actorRole,
      onBehalfOf: log.onBehalfOf,
      memo: log.memo ?? '',
      task: { id: taskId, name: task?.name ?? '', courseName: task?.courseName ?? '' },
    }));
  });
  recent.sort((a, b) => b.at.localeCompare(a.at));
  const sample = (logId: number, action: TaskLogAction, taskId: number, at: string): FeedItem => ({
    logId,
    at,
    action,
    actor: { email: 'user01@example.com', name: '담당자 예시' },
    actorRole: 'ASSIGNEE',
    onBehalfOf: null,
    memo: '',
    task: { id: taskId, name: `할 일 ${taskId}`, courseName: '과정 1' },
  });
  return [...recent, sample(-1, 'REVIEW', 1, '2026-10-30T17:05:00'), sample(-2, 'COMPLETE', 2, '2026-10-29T10:20:00'), sample(-3, 'MEMO', 9, '2026-10-28T09:00:00')];
}

/** 지금 로그인한 사람이 리더·관리자인지 */
function isLeader() {
  return (currentUser()?.roles ?? []).some((r) => r.role === 'LEADER' || r.role === 'ADMIN');
}

/** 리더 확인: 완료 상태로 바꾸고 기록을 남긴다 */
function confirm(task: Task) {
  task.isConfirmed = true;
  task.status = 'DONE';
  addLog(task.id, 'REVIEW', null);
}

/** 다른 사람이 맡은 공통 업무인지 (그러면 나는 보기만 한다) */
function ownedByOther(task: Task) {
  return task.owner !== null && task.owner.email !== currentUser()?.email;
}

/** 맡기 대상: 영역 없는 미완료 할 일 (서버 TaskActionPolicy.claimable과 같은 조건) */
function claimable(task: Task) {
  return task.area === null && !task.isDone && task.status !== 'ALWAYS';
}

function toDetail(task: Task): TaskDetail {
  const { canConfirm: _unused, canResolveAttention: _unusedToo, ...rest } = task;
  const always = task.status === 'ALWAYS';
  const me = currentUser()?.email;
  const isCourseAssignee = task.assignees.some((a) => a.email === me);
  // 다른 담당자가 맡은 공통 업무는 담당자로서 완료·메모할 수 없다 (리더·관리자는 대신 처리 가능)
  const viewOnly = ownedByOther(task) && !isLeader();
  return {
    ...rest,
    performer: null,
    system: null,
    linkedDocument: null,
    logs: logs.get(task.id) ?? [],
    permissions: {
      canComplete: !always && !task.isDone && !viewOnly,
      // 리더가 보기만 하는 다른 영역 할 일(canConfirm false)은 처리 버튼을 주지 않는다
      canCancel: !always && task.isDone && !task.isConfirmed && !(isLeader() && !task.canConfirm),
      canConfirm: isLeader() && task.status === 'AWAITING_REVIEW' && task.canConfirm,
      canCancelReview: false,
      canMemo: !viewOnly,
      canClaim: claimable(task) && task.owner === null && isCourseAssignee,
      canReleaseClaim: claimable(task) && task.owner !== null && (task.owner.email === me || isLeader()),
      canAssignOwner: claimable(task) && isLeader(),
      // 서버: needsAttention이고 확인 범위의 리더·관리자. 목은 목록 값(리더가 볼 때 기준)을 그대로 쓴다
      canResolveAttention: isLeader() && task.needsAttention && task.canResolveAttention,
    },
  };
}

/** 맡기 요청 공통 검사: 공통 업무가 아니면 409, 완료됐으면 409 (서버와 같은 순서) */
function ownerTarget(id: unknown) {
  const task = findTask(id);
  if (task instanceof Response) return task;
  if (task.area !== null) return fail(409, 'TASK_NOT_COMMON', '영역이 정해진 할 일은 과정 담당 배정으로 맡습니다.');
  if (!claimable(task)) return fail(409, 'TASK_ALREADY_DONE', '이미 완료된 할 일입니다.');
  return task;
}

/** 로그인 확인 후 주소의 id로 할 일을 찾는다 */
function findTask(id: unknown) {
  if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
  return tasks.find((t) => t.id === Number(id)) ?? fail(404, 'NOT_FOUND', '할 일을 찾을 수 없습니다.');
}

export const taskHandlers = [
  http.get(`${API}/home/assignee`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const body: AssigneeHome = {
      asOf: '2026-11-13',
      counts: { overdue: countBy('OVERDUE'), dueSoon: countBy('DUE_SOON'), awaitingReview: countBy('AWAITING_REVIEW'), courses: 1 },
      month: { due: 8, done: 2 },
      past: { due: 4, done: 2 },
      nextTask: null,
      week: [],
    };
    return HttpResponse.json(body);
  }),

  http.get(`${API}/tasks/my`, ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const url = new URL(request.url);
    const statuses = url.searchParams.get('status')?.split(',');
    const size = Number(url.searchParams.get('size') ?? 20);
    const matched = tasks
      // 다른 담당자가 맡은 공통 업무는 「내 할 일」에서 빠진다 (운영 측 11/16 답변)
      .filter((t) => (!statuses || statuses.includes(t.status)) && !ownedByOther(t))
      .sort((a, b) => (a.dueDate ?? '9999').localeCompare(b.dueDate ?? '9999'));
    return HttpResponse.json({ items: matched.slice(0, size), page: 1, size, total: matched.length });
  }),

  http.get(`${API}/tasks/:id`, ({ params }) => {
    const task = findTask(params.id);
    return task instanceof Response ? task : HttpResponse.json(toDetail(task));
  }),

  http.post(`${API}/tasks/:id/complete`, async ({ params, request }) => {
    const task = findTask(params.id);
    if (task instanceof Response) return task;
    const body = (await request.json().catch(() => ({}))) as { memo?: string };
    task.isDone = true;
    task.status = task.reviewRequired ? 'AWAITING_REVIEW' : 'DONE';
    addLog(task.id, 'COMPLETE', body.memo ?? null);
    return HttpResponse.json(toDetail(task));
  }),

  http.post(`${API}/tasks/:id/cancel`, ({ params }) => {
    const task = findTask(params.id);
    if (task instanceof Response) return task;
    task.isDone = false;
    task.status = 'DUE_SOON';
    addLog(task.id, 'CANCEL', null);
    return HttpResponse.json(toDetail(task));
  }),

  http.post(`${API}/tasks/:id/memo`, async ({ params, request }) => {
    const task = findTask(params.id);
    if (task instanceof Response) return task;
    const body = (await request.json()) as { memo: string };
    addLog(task.id, 'MEMO', body.memo);
    return HttpResponse.json(toDetail(task));
  }),

  // 공통 업무 맡기 (서버와 같이 처리 기록은 남기지 않고 감사 로그에만 남긴다)
  http.post(`${API}/tasks/:id/claim`, ({ params }) => {
    const task = ownerTarget(params.id);
    if (task instanceof Response) return task;
    const me = currentUser();
    if (task.owner?.email === me?.email) return HttpResponse.json(toDetail(task));
    if (task.owner) return fail(409, 'TASK_ALREADY_CLAIMED', '이미 다른 담당자가 맡은 할 일입니다.');
    const mine = task.assignees.find((a) => a.email === me?.email);
    if (!mine) return fail(403, 'FORBIDDEN', '이 과정의 담당자만 맡을 수 있습니다.');
    task.owner = mine;
    return HttpResponse.json(toDetail(task));
  }),

  http.post(`${API}/tasks/:id/claim/cancel`, ({ params }) => {
    const task = ownerTarget(params.id);
    if (task instanceof Response) return task;
    if (!task.owner) return HttpResponse.json(toDetail(task));
    if (task.owner.email !== currentUser()?.email && !isLeader()) {
      return fail(403, 'FORBIDDEN', '맡은 사람이나 리더·관리자만 취소할 수 있습니다.');
    }
    task.owner = null;
    return HttpResponse.json(toDetail(task));
  }),

  http.put(`${API}/tasks/:id/owner`, async ({ params, request }) => {
    const task = ownerTarget(params.id);
    if (task instanceof Response) return task;
    if (!isLeader()) return fail(403, 'FORBIDDEN', '맡을 사람 지정 권한이 없습니다.');
    const { email } = (await request.json().catch(() => ({}))) as { email?: string | null };
    if (!email) {
      task.owner = null;
      return HttpResponse.json(toDetail(task));
    }
    const person = task.assignees.find((a) => a.email === email.trim());
    if (!person) return fail(422, 'OWNER_NOT_ASSIGNEE', '이 과정의 담당자만 맡을 수 있습니다.');
    task.owner = person;
    return HttpResponse.json(toDetail(task));
  }),

  http.get(`${API}/home/leader`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    if (!isLeader()) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
    const body: LeaderHome = {
      scopes: [{ scopeType: 'ORG_UNIT', scopeValue: '조직 단위 1' }],
      publicOrgUnits: [],
      awaitingReview: countBy('AWAITING_REVIEW'),
      overdueTrend: [],
      courseProgress: courses.map((c, i) => ({ courseId: c.id, name: c.name, progress: [75, 10][i] ?? 50 })),
      feed: feedItems(),
    };
    return HttpResponse.json(body);
  }),

  http.get(`${API}/home/leader/feed`, ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    if (!isLeader()) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
    const size = Number(new URL(request.url).searchParams.get('size') ?? 20);
    const items = feedItems();
    return HttpResponse.json({ items: items.slice(0, size), page: 1, size, total: items.length });
  }),

  http.get(`${API}/tasks`, ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    if (!isLeader()) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
    const statuses = new URL(request.url).searchParams.get('status')?.split(',');
    const matched = tasks.filter((t) => !statuses || statuses.includes(t.status));
    return HttpResponse.json({ items: matched, page: 1, size: 100, total: matched.length });
  }),

  http.post(`${API}/tasks/review`, async ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const { taskIds } = (await request.json()) as { taskIds: number[] };
    const result: BulkReviewResult = { succeeded: [], failed: [] };
    for (const id of taskIds) {
      const task = tasks.find((t) => t.id === id);
      if (task && task.canConfirm && task.status === 'AWAITING_REVIEW') {
        confirm(task);
        result.succeeded.push(id);
      } else {
        result.failed.push({ id, code: 'FORBIDDEN' });
      }
    }
    return HttpResponse.json(result);
  }),

  // 확인 필요 해결: 완료·확인은 그대로 두고 표시만 끈다 (서버와 같은 오류 순서)
  http.post(`${API}/tasks/:id/attention/resolve`, async ({ params, request }) => {
    const task = findTask(params.id);
    if (task instanceof Response) return task;
    if (task.status === 'ALWAYS') return fail(409, 'TASK_ALWAYS_OPEN', '상시 업무는 처리 대상이 아닙니다.');
    if (!task.needsAttention) return fail(409, 'TASK_NOT_NEEDS_ATTENTION', '확인 필요 할 일이 아닙니다.');
    if (!isLeader() || !task.canResolveAttention) return fail(403, 'FORBIDDEN', '확인 필요 해결 권한이 없습니다.');
    const body = (await request.json().catch(() => ({}))) as { memo?: string };
    task.needsAttention = false;
    task.canResolveAttention = false;
    addLog(task.id, 'ATTENTION_RESOLVE', body.memo?.trim() || null);
    return HttpResponse.json(toDetail(task));
  }),

  http.post(`${API}/tasks/:id/review`, ({ params }) => {
    const task = findTask(params.id);
    if (task instanceof Response) return task;
    if (!isLeader() || !task.canConfirm) return fail(403, 'FORBIDDEN', '확인할 수 없는 할 일입니다.');
    confirm(task);
    return HttpResponse.json(toDetail(task));
  }),
];
