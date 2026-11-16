import { api, apiDownload } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { Paged, Person } from '@/types/api';

/** 줄 분류: 추가 · 변경 · 그대로 · 이번 파일에 없음(지우지 않음) · 오류 */
export type ImportRowKind = 'ADD' | 'CHANGE' | 'SAME' | 'MISSING' | 'ERROR';

export type ImportIssue = { code: string; message: string };

export type ImportRow = {
  /** 데이터 줄 순번(머리글 다음 줄이 1). 「이번 파일에 없음」은 파일에 줄이 없어 null */
  line: number | null;
  externalKey: string;
  name: string;
  kind: ImportRowKind;
  /** CHANGE일 때 바뀌는 항목. 명세에 모양이 없어 {field, before, after}로 가정 */
  changes: { field: string; before: string | null; after: string | null }[];
  /** 줄 오류. 하나라도 있으면 적용할 수 없다 */
  errors: ImportIssue[];
  /** 경고(예: UNKNOWN_USER — 없는 이메일은 오류가 아니라 미배정으로 등록) */
  warnings: ImportIssue[];
};

export type ImportCounts = { add: number; change: number; same: number; missing: number; error: number };

/** 미리보기 결과. 저장하지 않으며, 적용할 때 jobId를 쓴다 */
export type ImportPreview = { jobId: number; summary: ImportCounts; rows: ImportRow[] };

export type ImportApplied = { added: number; changed: number; recalculatedTasks: number };

/** 가져오기 작업 기록 (kind·status 값은 백엔드 `ImportJobStore`·`ConfigKind` 기준) */
export type ImportJob = {
  id: number;
  /** 과정 가져오기 COURSE, 설정 가져오기 TEMPLATE · LIST · SETTING */
  kind: 'COURSE' | 'TEMPLATE' | 'LIST' | 'SETTING';
  fileName: string;
  actor: Person;
  at: string;
  status: 'PREVIEW' | 'APPLIED' | 'CANCELED';
  counts: ImportCounts;
};

export type ImportsQuery = { page?: number; size?: number };

/** 현재 영역 목록 기준의 CSV 양식(헤더만). UTF-8 BOM 첨부 파일 */
export function downloadCourseImportTemplate() {
  return apiDownload('/admin/courses/import/template.csv');
}

/**
 * CSV를 올려 검증만 한다(저장 안 함). 오류 줄이 하나라도 있으면 적용되지 않으므로
 * 모든 오류를 고친 파일로 다시 미리보기해야 한다. 파일은 최대 5MB.
 */
export function previewCourseImport(file: File) {
  const form = new FormData();
  form.append('file', file);
  return api<ImportPreview>('/admin/courses/import?dryRun=true', { method: 'POST', body: form });
}

/** 미리보기한 가져오기를 적용한다. 오류 줄이 있으면 서버가 422로 거부한다 */
export function applyImport(jobId: number) {
  return api<ImportApplied>(`/admin/imports/${jobId}/apply`, { method: 'POST' });
}

export function getImports(query: ImportsQuery = {}) {
  return api<Paged<ImportJob>>(`/admin/imports${toQueryString(query)}`);
}
