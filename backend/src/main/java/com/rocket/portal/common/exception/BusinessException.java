package com.rocket.portal.common.exception;

import lombok.Getter;

import java.io.Serial;

/**
 * 업무 규칙 위반. {@link GlobalExceptionHandler} 가 명세서 공통 오류 형식으로 바꿔 응답한다.
 * 메시지를 따로 주지 않으면 {@link ErrorCode} 의 기본 메시지를 쓴다.
 */
@Getter
public class BusinessException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
