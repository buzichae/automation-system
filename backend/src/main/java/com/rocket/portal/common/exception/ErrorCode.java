package com.rocket.portal.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * API 오류 코드 (HTTP 상태 + 코드 + 한글 메시지).
 * 코드·메시지는 명세서 v4 README 공통 에러와 각 문서의 Errors 표를 따른다.
 * 새 코드가 필요하면 명세서에서 먼저 찾고, 없으면 TODO(확인 필요)로 남긴다.
 */
@Getter
public enum ErrorCode {

    // 공통 (README)
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "입력값 유효성 검증 실패"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    /** 08-admin-system.md 연동 API: 서비스 토큰이 없거나 틀렸거나 폐기됨 (P04) */
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "유효하지 않거나 폐기된 토큰입니다."),
    ACCOUNT_PENDING(HttpStatus.FORBIDDEN, "승인 대기 중인 계정입니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    OUT_OF_SCOPE(HttpStatus.FORBIDDEN, "담당 범위 밖의 요청입니다."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류"),

    // TODO(확인 필요): 명세서에 없는 코드. 없는 경로·지원하지 않는 메서드도 같은 오류 형식으로 내려 주려고 둠
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 경로를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),

    // 01-auth.md
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 일치하지 않습니다."),
    DOMAIN_NOT_ALLOWED(HttpStatus.FORBIDDEN, "허용되지 않은 도메인입니다."),
    ACCOUNT_INACTIVE(HttpStatus.FORBIDDEN, "비활성화된 계정입니다."),

    // 06-admin-users-master.md (메시지·코드는 명세서 제안 그대로)
    ROLE_NOT_ALLOWED(HttpStatus.FORBIDDEN, "리더는 관리자 역할을 지정할 수 없습니다."),
    USER_NOT_PENDING(HttpStatus.CONFLICT, "승인 대기 상태가 아닙니다."),
    LAST_ADMIN(HttpStatus.UNPROCESSABLE_CONTENT, "마지막 관리자는 제거할 수 없습니다."),
    NAME_DUPLICATE(HttpStatus.CONFLICT, "이미 있는 이름입니다."),
    // TODO(확인 필요): 명세서에 없는 코드. 영역 code 는 등록 후 못 바꾸는 유일 값이라 이름과 따로 알려 준다
    CODE_DUPLICATE(HttpStatus.CONFLICT, "이미 있는 코드입니다."),
    // TODO(확인 필요): 명세서에 없는 코드. 승인 대기 계정은 승인·거절 API 로만 처리한다
    USER_PENDING(HttpStatus.CONFLICT, "승인 대기 사용자는 승인·거절로 처리합니다."),
    // TODO(추후 논의): 명세서에 없는 코드. 사용자 미리 등록 (운영 측 답변 11/16, API 모양은 백엔드 제안)
    EMAIL_DUPLICATE(HttpStatus.CONFLICT, "이미 등록된 이메일입니다."),

    // 06-admin-users-master.md 휴무일 (메시지·코드는 명세서 제안 그대로)
    HOLIDAY_DUPLICATE(HttpStatus.CONFLICT, "이미 등록된 날짜입니다."),
    HOLIDAY_READONLY(HttpStatus.FORBIDDEN, "공휴일은 삭제할 수 없습니다."),
    HOLIDAY_SYNC_FAILED(HttpStatus.BAD_GATEWAY, "공휴일 갱신에 실패했습니다. 기존 목록을 유지합니다."),
    // 02-tasks.md
    TASK_ALREADY_DONE(HttpStatus.CONFLICT, "이미 완료된 할 일입니다."),
    TASK_NOT_DONE(HttpStatus.CONFLICT, "완료 상태가 아닙니다."),
    TASK_ALWAYS_OPEN(HttpStatus.CONFLICT, "상시 업무는 완료할 수 없습니다. 메모를 남겨주세요."),
    TASK_NOT_CONFIRMABLE(HttpStatus.CONFLICT, "확인할 수 없는 할 일입니다."),
    TASK_NOT_CONFIRMED(HttpStatus.CONFLICT, "확인된 할 일이 아닙니다."),
    TASK_NOT_ALWAYS(HttpStatus.CONFLICT, "상시 업무에만 메모를 남길 수 있습니다."),
    // TODO(추후 논의): 명세서에 없는 코드. 공통 업무 맡기 (운영 측 답변 11/16, API 모양은 백엔드 제안)
    TASK_NOT_COMMON(HttpStatus.CONFLICT, "영역이 정해진 할 일은 과정 담당 배정으로 맡습니다."),
    TASK_ALREADY_CLAIMED(HttpStatus.CONFLICT, "이미 다른 담당자가 맡은 할 일입니다."),
    OWNER_NOT_ASSIGNEE(HttpStatus.UNPROCESSABLE_CONTENT, "이 과정의 담당자만 맡을 수 있습니다."),
    // 명세서에 없는 코드. 확인 필요 해결 표시 (운영 측 요청, API 모양은 백엔드 제안)
    TASK_NOT_NEEDS_ATTENTION(HttpStatus.CONFLICT, "확인 필요 항목이 아닙니다."),

    // 04-ask-documents.md (NLP 프록시에서 Spring 이 만드는 코드, 메시지·코드는 명세서 그대로)
    NLP_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "물어보기 서비스에 연결할 수 없습니다."),
    NLP_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "물어보기 서비스 응답이 늦습니다."),

    // 05-admin-courses.md
    KEY_DUPLICATE(HttpStatus.CONFLICT, "같은 사업에 이미 있는 템플릿 키입니다."),
    EXTERNAL_KEY_DUPLICATE(HttpStatus.CONFLICT, "이미 있는 외부 키입니다."),
    EXTERNAL_KEY_ARCHIVED(HttpStatus.CONFLICT, "보관된 과정의 외부 키입니다. 먼저 복원하세요."),
    COURSE_NOT_ARCHIVED(HttpStatus.CONFLICT, "보관된 과정이 아닙니다."),
    UNSUPPORTED_FILE_TYPE(HttpStatus.BAD_REQUEST, "지원하지 않는 파일 형식입니다."),
    FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "파일이 너무 큽니다."),
    IMPORT_NOT_APPLICABLE(HttpStatus.CONFLICT, "미리보기 상태가 아닌 작업입니다."),
    IMPORT_HAS_ERRORS(HttpStatus.UNPROCESSABLE_CONTENT,
            "오류 줄이 있어 적용할 수 없습니다. 모든 오류를 고친 파일로 다시 미리보기하세요."),

    // 08-admin-system.md
    ALERT_SEND_FAILED(HttpStatus.BAD_GATEWAY, "알림 발송에 실패했습니다.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }
}
