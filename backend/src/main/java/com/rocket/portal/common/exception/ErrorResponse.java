package com.rocket.portal.common.exception;

import java.util.List;

/**
 * 오류 응답 본문 (명세서 v3 README 공통 형식).
 * <pre>
 * { "error": { "code": "TASK_ALREADY_DONE", "message": "이미 완료된 할 일입니다.", "fields": [] } }
 * </pre>
 * fields 는 입력값 오류일 때만 채우고, 그 외에는 빈 배열.
 */
public record ErrorResponse(Body error) {

    public static ErrorResponse of(ErrorCode code) {
        return of(code, code.getMessage());
    }

    public static ErrorResponse of(ErrorCode code, String message) {
        return new ErrorResponse(new Body(code.name(), message, List.of()));
    }

    public static ErrorResponse ofFields(List<FieldError> fields) {
        ErrorCode code = ErrorCode.VALIDATION_FAILED;
        return new ErrorResponse(new Body(code.name(), code.getMessage(), List.copyOf(fields)));
    }

    public record Body(String code, String message, List<FieldError> fields) {
    }

    /** 잘못된 입력 필드 하나. TODO(확인 필요): fields 항목 모양은 명세서에 없어 {field, message} 로 둠 */
    public record FieldError(String field, String message) {
    }
}
