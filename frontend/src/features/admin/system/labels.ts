import type { SettingsImportTarget, TransferKind } from './api';

/** 감사 로그 동작 이름(서버 `AuditAction`) → 화면 이름. 모르는 값은 서버 값 그대로 보인다 */
export const AUDIT_ACTION_LABEL: Record<string, string> = {
  USER_APPROVE: '가입 승인',
  USER_REJECT: '가입 거절',
  USER_ROLES_CHANGE: '역할 변경',
  USER_UPDATE: '사용자 수정',
  USER_CREATE: '사용자 등록',
  MASTER_CREATE: '기준 정보 등록',
  MASTER_UPDATE: '기준 정보 수정',
  HOLIDAY_CREATE: '휴무일 추가',
  HOLIDAY_DELETE: '휴무일 삭제',
  HOLIDAY_SYNC: '공휴일 갱신',
  TEMPLATE_CREATE: '템플릿 등록',
  TEMPLATE_UPDATE: '템플릿 수정',
  COURSE_CREATE: '과정 등록',
  COURSE_ASSIGNEES_CHANGE: '담당자 변경',
  COURSE_RESCHEDULE: '일정 변경',
  COURSE_IMPORT: '과정 가져오기',
  COURSE_IMPORT_UPDATE: '가져오기로 과정 변경',
  COURSE_DELETE: '과정 삭제',
  COURSE_RESTORE: '과정 복원',
  SETTING_UPDATE: '설정 변경',
  API_CLIENT_ISSUE: '토큰 발급',
  API_CLIENT_REVOKE: '토큰 폐기',
  CONFIG_IMPORT: '설정 가져오기',
  TASK_COMPLETE: '할 일 완료',
  TASK_CANCEL: '완료 취소',
  TASK_REVIEW: '리더 확인',
  TASK_REVIEW_CANCEL: '확인 취소',
  TASK_MEMO: '메모',
  TASK_ATTENTION_RESOLVE: '확인 필요 해결',
  TASK_OWNER_CHANGE: '맡은 사람 변경',
};

export const TRANSFER_KIND_LABEL: Record<TransferKind, string> = {
  templates: '템플릿',
  lists: '목록 (사업·영역·조직 단위)',
  settings: '설정',
};

export const IMPORT_TARGET_LABEL: Record<SettingsImportTarget, string> = {
  templates: '템플릿',
  businesses: '사업',
  orgUnits: '조직 단위',
  areas: '영역',
  settings: '설정',
};
