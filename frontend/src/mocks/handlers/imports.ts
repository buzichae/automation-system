import { http, HttpResponse } from 'msw';
import { env } from '@/config/env';
import type { ImportPreview, ImportRow } from '@/features/admin/imports';
import { areas, currentUser } from '../data/db';
import { courses } from '../data/tasks';
import { fail } from './errors';

const API = `${env.basePath}/api`;
const DATE = /^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/;

/** 미리보기 작업 id → 적용할 때 쓸 줄 판정 결과 */
const jobs = new Map<number, ImportRow[]>();
let nextJobId = 1;

/** CSV 한 줄 검사 (외부 키·날짜·정원만 흉내 낸다) */
function checkRow(cells: Record<string, string>, line: number): ImportRow {
  const key = cells.external_key ?? '';
  const errors = [];
  if (!key) errors.push({ code: 'EXTERNAL_KEY_REQUIRED', message: '외부 키가 비어 있어요' });
  if (!DATE.test(cells.start_date ?? '') || !DATE.test(cells.end_date ?? '')) {
    errors.push({ code: 'DATE_FORMAT', message: '날짜는 YYYY-MM-DD 형식이어야 해요' });
  } else if (cells.end_date < cells.start_date) {
    errors.push({ code: 'END_BEFORE_START', message: '종료일이 시작일보다 빨라요' });
  }
  if (!/^\d+$/.test(cells.capacity ?? '')) errors.push({ code: 'CAPACITY_NOT_NUMBER', message: '정원은 숫자여야 해요' });

  const existing = courses.find((c) => c.externalKey === key);
  const changes = existing
    ? [
        ...(existing.startDate !== cells.start_date ? [{ field: '시작일', before: existing.startDate, after: cells.start_date }] : []),
        ...(existing.endDate !== cells.end_date ? [{ field: '종료일', before: existing.endDate, after: cells.end_date }] : []),
      ]
    : [];
  const kind = errors.length ? 'ERROR' : !existing ? 'ADD' : changes.length ? 'CHANGE' : 'SAME';
  return { line, externalKey: key, name: cells.name ?? '', kind, changes: kind === 'ERROR' ? [] : changes, errors, warnings: [] };
}

export const importHandlers = [
  // 양식: 머리글 한 줄(UTF-8 BOM, CRLF). 담당자 열은 사용 중인 영역 수만큼
  http.get(`${API}/admin/courses/import/template.csv`, () => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const areaColumns = areas.filter((a) => a.active).map((_, i) => `assignee_area${i + 1}`);
    const header = ['external_key', 'business', 'name', 'start_date', 'end_date', 'capacity', 'org_unit', ...areaColumns].join(',');
    return new HttpResponse(`\uFEFF${header}\r\n`, {
      headers: { 'Content-Type': 'text/csv; charset=UTF-8', 'Content-Disposition': 'attachment; filename="course_import_template.csv"' },
    });
  }),

  http.post(`${API}/admin/courses/import`, async ({ request }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const file = (await request.formData()).get('file');
    if (!(file instanceof File)) return fail(400, 'VALIDATION_FAILED', '파일을 올려 주세요.');
    const [header = '', ...lines] = (await file.text()).replace(/^﻿/, '').split(/\r?\n/).filter((l) => l.trim() !== '');
    const names = header.split(',');
    const rows = lines.map((l, i) => checkRow(Object.fromEntries(l.split(',').map((v, j) => [names[j], v.trim()])), i + 1));
    const count = (k: string) => rows.filter((r) => r.kind === k).length;
    const jobId = nextJobId++;
    jobs.set(jobId, rows);
    const body: ImportPreview = {
      jobId,
      summary: { add: count('ADD'), change: count('CHANGE'), same: count('SAME'), missing: 0, error: count('ERROR') },
      rows,
    };
    return HttpResponse.json(body);
  }),

  http.post(`${API}/admin/imports/:jobId/apply`, ({ params }) => {
    if (!currentUser()) return fail(401, 'UNAUTHENTICATED', '로그인이 필요합니다.');
    const rows = jobs.get(Number(params.jobId));
    if (!rows) return fail(404, 'NOT_FOUND', '가져오기 작업을 찾을 수 없습니다.');
    if (rows.some((r) => r.kind === 'ERROR')) return fail(422, 'IMPORT_HAS_ERRORS', '오류가 있는 줄이 있어 적용할 수 없습니다.');
    jobs.delete(Number(params.jobId));
    return HttpResponse.json({
      added: rows.filter((r) => r.kind === 'ADD').length,
      changed: rows.filter((r) => r.kind === 'CHANGE').length,
      recalculatedTasks: rows.filter((r) => r.kind === 'CHANGE').length * 3,
    });
  }),
];
