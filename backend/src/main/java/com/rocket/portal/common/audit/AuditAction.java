package com.rocket.portal.common.audit;

/**
 * 감사 로그 동작 (audit_log.action). 화면의 감사 로그 조회(GET /api/admin/audit)에서 이 이름으로 거른다.
 * 다른 동작(완료·취소·배정 변경 등)은 그 API 를 만들 때 추가한다.
 */
public enum AuditAction {

    /** 가입 승인 (소속·영역·역할 지정) */
    USER_APPROVE,
    /** 관리자가 사용자를 미리 등록 (이메일·이름·소속·영역·역할, 바로 활성) */
    USER_CREATE,
    /** 가입 거절 (승인 대기 → 비활성, 사유 포함) */
    USER_REJECT,
    /** 역할·범위 변경 */
    USER_ROLES_CHANGE,
    /** 사용자 수정 (이름·소속·영역·활성/비활성) */
    USER_UPDATE,
    /** 기준 정보 등록 (대상 BUSINESS · AREA · ORG_UNIT) */
    MASTER_CREATE,
    /** 기준 정보 수정 (바뀐 항목의 이전·이후 값) */
    MASTER_UPDATE,
    /** 회사 휴무일 추가 (날짜·이름, 마감을 다시 계산한 할 일 수) */
    HOLIDAY_CREATE,
    /** 회사 휴무일 삭제 (날짜·이름, 마감을 다시 계산한 할 일 수) */
    HOLIDAY_DELETE,
    /** 공휴일 갱신으로 바뀐 것이 있을 때 (대상 HOLIDAY, 대상 ID 없음. 추가·삭제·이름 변경 날짜와 재계산 건수). 자동 갱신은 처리한 사람 없음 */
    HOLIDAY_SYNC,
    /** 템플릿 항목 등록 (콘텐츠 수정) */
    TEMPLATE_CREATE,
    /** 템플릿 항목 수정. 미완료 할 일 재계산 건수 포함 */
    TEMPLATE_UPDATE,
    /** 과정 등록 (담당 배정, 만든 할 일 수 포함) */
    COURSE_CREATE,
    /** 과정 담당 배정 변경 (영역별 이전·이후 이메일) */
    COURSE_ASSIGNEES_CHANGE,
    /** 과정 일정 변경 (이력은 course_schedule_history 에도 남음) */
    COURSE_RESCHEDULE,
    /** 과정 CSV 가져오기 적용 1회 (대상 IMPORT_JOB. 파일 이름·건수). 추가된 과정은 COURSE_CREATE 로 따로 남음 */
    COURSE_IMPORT,
    /** CSV 가져오기로 바뀐 과정 하나 (바뀐 항목, 재계산 건수, 가져오기 작업 ID) */
    COURSE_IMPORT_UPDATE,
    /** 관리자 설정 변경 (대상 SETTING, 바뀐 항목의 이전·이후 값) */
    SETTING_UPDATE,
    /** 서비스 토큰 발급 (대상 API_CLIENT. 이름·권한·허용 사업·토큰 앞자리, 원문은 남기지 않음) */
    API_CLIENT_ISSUE,
    /** 서비스 토큰 폐기 (대상 API_CLIENT) */
    API_CLIENT_REVOKE,
    /** 할 일 완료 (대상 TASK. 원본은 completion_log, 여기엔 처리 기록 ID·역할·대신 처리 대상만) */
    TASK_COMPLETE,
    /** 할 일 완료 취소 */
    TASK_CANCEL,
    /** 리더 확인 */
    TASK_REVIEW,
    /** 리더 확인 취소 */
    TASK_REVIEW_CANCEL,
    /** 상시 업무 메모 */
    TASK_MEMO,
    /** 확인 필요 해결 표시 (질의응답 23·26번, 운영 측 요청) */
    TASK_ATTENTION_RESOLVE,
    /** 공통 업무를 맡은 사람 변경 (이전·이후 사용자 ID, via CLAIM 내가 맡기 · RELEASE 맡기 취소 · ASSIGN 지정) */
    TASK_OWNER_CHANGE,
    /** 과정 삭제. result ARCHIVED(보관) · DELETED(실제 삭제) (질의응답 28번) */
    COURSE_DELETE,
    /** 보관한 과정 복원 */
    COURSE_RESTORE,
    /** 설정 가져오기 적용 1회 (템플릿·목록·설정, 대상 IMPORT_JOB). 바뀐 항목은 각 관리 API 와 같은 기록이 따로 남음 */
    CONFIG_IMPORT
}
