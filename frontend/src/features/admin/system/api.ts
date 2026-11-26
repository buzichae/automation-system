import { api, apiDownload } from '@/lib/api/client';
import { toQueryString } from '@/lib/api/query-string';
import type { ImportIssue, ImportRowKind } from '@/features/admin/imports';
import type { Paged, Person } from '@/types/api';

/**
 * 시스템 설정. authMode·alertChannel·webhookConfigured·timezone은 서버 환경변수로 정하는 읽기 전용이다.
 * 웹훅 URL 같은 비밀값은 내려오지 않고 설정 여부(webhookConfigured)만 알려 준다.
 */
export type SystemSettings = {
  authMode: string;
  /** 허용 이메일 도메인 */
  allowedDomains: string[];
  /** 알림 채널 (해커톤은 디스코드, 운영은 슬랙) */
  alertChannel: string;
  webhookConfigured: boolean;
  /** 발송 시각 HH:mm */
  alertSendTime: string;
  /** 임박 기준 영업일 수 */
  dueSoonBusinessDays: number;
  timezone: string;
  /** 질문 기록 보관 일수. null이면 삭제하지 않는다 */
  questionLogRetentionDays: number | null;
};

/** 바뀐 필드만 보낸다. 읽기 전용 항목을 보내면 400 */
export type SettingsPatch = Partial<
  Pick<SystemSettings, 'allowedDomains' | 'alertSendTime' | 'dueSoonBusinessDays' | 'questionLogRetentionDays'>
>;

/**
 * 내보내기·가져오기 종류: 템플릿 · 목록(사업·영역·조직 단위) · 설정.
 * 의도·Q&A는 NLP 서비스가 원본이라 제외한다(API 명세 v4).
 * 물어보기 기준값(확신 기준값·후보 수)도 NLP 설정으로 옮겨져 `PATCH /admin/ask-settings`(물어보기 연동)로 바꾼다.
 */
export type TransferKind = 'templates' | 'lists' | 'settings';

/** 묶음 이름: templates(템플릿) · businesses · orgUnits · areas(목록) · settings(설정) */
export type SettingsImportTarget = 'templates' | 'businesses' | 'orgUnits' | 'areas' | 'settings';

/** 설정 가져오기 미리보기의 항목 하나 */
export type SettingsImportRow = {
  target: SettingsImportTarget;
  /** 그 묶음 안 순번(1부터). 「이번 파일에 없음」은 null */
  line: number | null;
  /** 템플릿 「사업 / 템플릿 키」, 사업·조직 단위 이름, 영역 code, 설정은 settings */
  key: string;
  kind: ImportRowKind;
  changes: { field: string; before: string | null; after: string | null }[];
  /** 하나라도 있으면 적용할 수 없다(예: UNKNOWN_BUSINESS → lists를 먼저 가져오기) */
  errors: ImportIssue[];
};

/** 설정 가져오기 미리보기. 저장하지 않으며, 적용은 과정 가져오기와 같은 `useApplyImport`(jobId)를 쓴다 */
export type SettingsImportPreview = {
  jobId: number;
  kind: TransferKind;
  /** 묶음별 건수 */
  changes: { target: SettingsImportTarget; add: number; change: number; same: number; missing: number; error: number }[];
  rows: SettingsImportRow[];
};

export type AuditQuery = {
  /** 날짜 범위 */
  from?: string;
  to?: string;
  /** 사용자 이메일 */
  user?: string;
  /** 동작 이름 (서버 값 그대로) */
  action?: string;
  page?: number;
  size?: number;
};

/** 감사 로그 한 줄. 질문 기록을 지워도 질문 내용은 남기지 않는다 */
export type AuditEntry = {
  id: number;
  at: string;
  /** 동작한 사람. 시스템이 한 일이면 null일 수 있다 */
  actor: Person | null;
  /** 동작 이름. 서버가 정하는 값이라 고정 목록으로 두지 않는다 (예: COURSE_IMPORT) */
  action: string;
  targetType: string;
  targetId: number | null;
  detail: string | null;
  /** 저장한 변경 내용 그대로(명세서에 없는 추가 필드). 동작마다 모양이 달라 화면은 펼쳐 보이기만 한다 */
  changes: Record<string, unknown> | null;
};

export function getSettings() {
  return api<SystemSettings>('/admin/settings');
}

export function updateSettings(patch: SettingsPatch) {
  return api<SystemSettings>('/admin/settings', { method: 'PATCH', body: JSON.stringify(patch) });
}

/** 설정된 채널로 테스트 알림을 보낸다. 실패하면 502 ALERT_SEND_FAILED */
export function sendAlertTest() {
  return api<{ sent: boolean }>('/admin/settings/alert-test', { method: 'POST' });
}

/** 설정을 파일로 내보낸다(JSON 첨부 파일). 웹훅 URL·비밀번호는 들어 있지 않다 */
export function exportSettings(kind: TransferKind) {
  return apiDownload(`/admin/export${toQueryString({ kind })}`);
}

/** 내보낸 파일을 올려 바뀌는 내용만 미리 본다(저장 안 함) */
export function previewSettingsImport(kind: TransferKind, file: File) {
  const form = new FormData();
  form.append('file', file);
  return api<SettingsImportPreview>(`/admin/import${toQueryString({ kind, dryRun: true })}`, {
    method: 'POST',
    body: form,
  });
}

/** 주요 동작 이력(완료·취소·확인·배정 변경·가입 승인·콘텐츠 수정 등) */
export function getAuditLogs(query: AuditQuery = {}) {
  return api<Paged<AuditEntry>>(`/admin/audit${toQueryString(query)}`);
}
