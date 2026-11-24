package com.rocket.portal.common.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.DisconnectedClientHelper;

import java.util.List;

/**
 * 컨트롤러에서 나온 예외를 명세서 공통 오류 형식({@link ErrorResponse})으로 바꾼다.
 * 인증·인가 실패(401·403)는 컨트롤러 전에 Security 필터에서 같은 형식으로 응답한다 → security/JsonErrorWriter
 * 500 응답에는 스택 트레이스·SQL 을 내보내지 않는다 (로그에만 남김).
 * 브라우저가 먼저 연결을 끊은 경우(새로고침·페이지 이동 중 응답 쓰기 실패)는 오류가 아니라 DEBUG 한 줄만 남긴다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
        ErrorCode code = e.getErrorCode();
        return ResponseEntity.status(code.getStatus()).body(ErrorResponse.of(code, e.getMessage()));
    }

    /** {@code @Valid} 검증 실패 → 400 VALIDATION_FAILED + 필드별 메시지 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        List<ErrorResponse.FieldError> fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> new ErrorResponse.FieldError(f.getField(), f.getDefaultMessage()))
                .toList();
        return ResponseEntity.badRequest().body(ErrorResponse.ofFields(fields));
    }

    /** 본문이 없거나 JSON 형식이 깨짐 → 400 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadable() {
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of(ErrorCode.VALIDATION_FAILED, "요청 본문을 읽을 수 없습니다."));
    }

    /** 경로·쿼리 값의 형식이 틀림 (예: /api/admin/users/abc) → 400 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest().body(ErrorResponse.ofFields(
                List.of(new ErrorResponse.FieldError(e.getName(), "형식이 올바르지 않습니다."))));
    }

    /** 필수 쿼리 값·multipart 파일이 없음 → 400 */
    @ExceptionHandler({MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    public ResponseEntity<ErrorResponse> handleMissing(Exception e) {
        String name = e instanceof MissingServletRequestParameterException p ? p.getParameterName()
                : ((MissingServletRequestPartException) e).getRequestPartName();
        return ResponseEntity.badRequest().body(ErrorResponse.ofFields(
                List.of(new ErrorResponse.FieldError(name, "값이 필요합니다."))));
    }

    /** 업로드 크기 제한(spring.servlet.multipart) 초과 → 413 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleTooLarge() {
        return respond(ErrorCode.FILE_TOO_LARGE);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound() {
        return respond(ErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethod() {
        return respond(ErrorCode.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        if (DisconnectedClientHelper.isClientDisconnectedException(e)) {
            // 받을 사람이 없어 응답을 쓰지 않는다 (예: ClientAbortException, AsyncRequestNotUsableException)
            log.debug("클라이언트가 연결을 끊음: {}", e.getClass().getSimpleName());
            return null;
        }
        log.error("처리하지 못한 오류", e);
        return respond(ErrorCode.INTERNAL_ERROR);
    }

    private static ResponseEntity<ErrorResponse> respond(ErrorCode code) {
        return ResponseEntity.status(code.getStatus()).body(ErrorResponse.of(code));
    }
}
