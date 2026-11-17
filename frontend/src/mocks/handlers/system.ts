import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { ApiClient, ApiClientLog } from '@/features/admin/api-clients';
import type { AuditEntry, SettingsImportPreview, SystemSettings } from '@/features/admin/system';
import { currentUser } from '../data/db';
import { fail } from './errors';

const API = `${env.basePath}/api`;

/** 개발용 가짜 설정·토큰·감사 로그. 새로고침하면 처음 상태로 돌아간다 */
const settings: SystemSettings = {
  authMode: 'test',
  allowedDomains: ['example.com'],
  alertChannel: 'DISCORD',
  webhookConfigured: true,
  alertSendTime: '09:00',
  dueSoonBusinessDays: 2,
  timezone: 'Asia/Seoul',
  questionLogRetentionDays: null,
};

const clients: ApiClient[] = [
  { id: 1, name: '예시 연동 시스템', scope: 'READ', businesses: [], createdAt: '2026-11-10T10:00:00+09:00', lastUsedAt: '2026-11-16T09:12:00+09:00', status: 'ACTIVE' },
];

const callLogs: ApiClientLog[] = Array.from({ length: 3 }, (_, i) => ({
  id: i + 1,
  clientId: 1,
  clientName: '예시 연동 시스템',
  at: `2026-11-16T09:1${i}:00+09:00`,
  method: 'GET',
  path: '/api/integration/courses/C-0001/summary',
  statusCode: i === 2 ? 404 : 200,
}));

const actions = ['USER_APPROVE', 'COURSE_CREATE', 'TASK_COMPLETE', 'SETTING_UPDATE', 'HOLIDAY_CREATE'];
const audits: AuditEntry[] = Array.from({ length: 25 }, (_, i) => ({
  id: 25 - i,
  at: `2026-11-${String(16 - (i % 10)).padStart(2, '0')}T1${i % 10}:00:00+09:00`,
  actor: { email: 'admin01@example.com', name: '관리자 예시' },
  action: actions[i % actions.length],
  targetType: 'EXAMPLE',
  targetId: i + 1,
  detail: `예시 기록 ${25 - i}`,
  changes: null,
}));

/** 설정 가져오기 미리보기 작업 id. 적용은 과정 가져오기와 같은 경로라 여기 없는 id는 다음 처리기로 넘긴다 */
const settingJobs = new Set<number>();
let nextJob = 1000;

function requireAdmin() {
  const me = currentUser();
  if (!me) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
  if (!me.roles.some((r) => r.role === 'ADMIN')) return fail(403, 'FORBIDDEN', '권한이 없습니다.');
  return null;
}

function paged<T>(items: T[], url: string) {
  const params = new URL(url).searchParams;
  const page = Number(params.get('page') ?? 1);
  const size = Number(params.get('size') ?? 20);
  return HttpResponse.json({ items: items.slice((page - 1) * size, page * size), page, size, total: items.length });
}

export const systemHandlers = [
  http.get(`${API}/admin/settings`, () => requireAdmin() ?? HttpResponse.json(settings)),

  http.patch(`${API}/admin/settings`, async ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    Object.assign(settings, (await request.json()) as Partial<SystemSettings>);
    return HttpResponse.json(settings);
  }),

  http.post(`${API}/admin/settings/alert-test`, () => requireAdmin() ?? HttpResponse.json({ sent: true })),

  http.get(`${API}/admin/export`, ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const kind = new URL(request.url).searchParams.get('kind') ?? 'settings';
    return new HttpResponse(JSON.stringify({ kind, exportedAt: '2026-11-17T10:00:00+09:00', items: [] }, null, 2), {
      headers: { 'Content-Type': 'application/json', 'Content-Disposition': `attachment; filename="${kind}.json"` },
    });
  }),

  http.post(`${API}/admin/import`, ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const kind = (new URL(request.url).searchParams.get('kind') ?? 'settings') as SettingsImportPreview['kind'];
    const jobId = nextJob++;
    settingJobs.add(jobId);
    const body: SettingsImportPreview = {
      jobId,
      kind,
      changes: [{ target: 'settings', add: 0, change: 1, same: 0, missing: 0, error: 0 }],
      rows: [{ target: 'settings', line: 1, key: 'settings', kind: 'CHANGE', changes: [{ field: 'dueSoonBusinessDays', before: '2', after: '3' }], errors: [] }],
    };
    return HttpResponse.json(body);
  }),

  http.post(`${API}/admin/imports/:jobId/apply`, ({ params }) => {
    const id = Number(params.jobId);
    if (!settingJobs.has(id)) return undefined; // 과정 가져오기 처리기로 넘김
    settingJobs.delete(id);
    return HttpResponse.json({ added: 0, changed: 1, recalculatedTasks: 0 });
  }),

  http.get(`${API}/admin/audit`, ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const params = new URL(request.url).searchParams;
    const action = params.get('action');
    return paged(audits.filter((a) => !action || a.action === action), request.url);
  }),

  http.get(`${API}/admin/api-clients`, ({ request }) => requireAdmin() ?? paged(clients, request.url)),

  http.post(`${API}/admin/api-clients`, async ({ request }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const body = (await request.json()) as { name: string; scope: 'READ' | 'WRITE'; businesses?: string[] };
    const client: ApiClient = {
      id: Math.max(0, ...clients.map((c) => c.id)) + 1,
      name: body.name,
      scope: body.scope,
      businesses: body.businesses ?? [],
      createdAt: '2026-11-17T10:00:00+09:00',
      lastUsedAt: null,
      status: 'ACTIVE',
    };
    clients.unshift(client);
    // 목 데이터용 가짜 원문 (실제 토큰 아님)
    return HttpResponse.json({ ...client, token: `mock-token-${client.id}-example` }, { status: 201 });
  }),

  http.delete(`${API}/admin/api-clients/:id`, ({ params }) => {
    const denied = requireAdmin();
    if (denied) return denied;
    const client = clients.find((c) => c.id === Number(params.id));
    if (!client) return fail(404, 'NOT_FOUND', '토큰을 찾을 수 없습니다.');
    client.status = 'REVOKED';
    return new HttpResponse(null, { status: 204 });
  }),

  http.get(`${API}/admin/api-clients/logs`, ({ request }) => requireAdmin() ?? paged(callLogs, request.url)),
];
