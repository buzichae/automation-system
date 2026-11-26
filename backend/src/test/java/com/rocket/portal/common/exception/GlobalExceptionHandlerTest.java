package com.rocket.portal.common.exception;

import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

import java.io.IOException;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("브라우저가 연결을 끊은 경우는 응답을 쓰지 않는다 (500 아님)")
    void clientDisconnected() {
        IOException aborted = new IOException("현재 연결은 사용자의 호스트 시스템의 소프트웨어의 의해 중단되었습니다");
        assertThat(handler.handleUnexpected(new AsyncRequestNotUsableException(
                "ServletResponse failed to flushBuffer", new ClientAbortException(aborted)))).isNull();
        assertThat(handler.handleUnexpected(new ClientAbortException(aborted))).isNull();
    }

    @Test
    @DisplayName("그 밖의 예외는 500 INTERNAL_ERROR")
    void unexpected() {
        ResponseEntity<ErrorResponse> response = handler.handleUnexpected(new IllegalStateException("x"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(Objects.requireNonNull(response.getBody()).error().code()).isEqualTo("INTERNAL_ERROR");
    }
}
