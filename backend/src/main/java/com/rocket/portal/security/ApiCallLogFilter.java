package com.rocket.portal.security;

import com.rocket.portal.integration.service.ApiCallLogWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 연동 API 호출을 모두 api_call_log 에 남긴다 (토큰 없음·틀림 401 포함, 그때 토큰 ID 는 null).
 * 연동 보안 체인 맨 앞에 두어 401·404 같은 응답 코드까지 기록한다. 빈으로 등록하지 않는다.
 */
@RequiredArgsConstructor
public class ApiCallLogFilter extends OncePerRequestFilter {

    private final ApiCallLogWriter writer;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } finally {
            Object clientId = request.getAttribute(ServiceTokenFilter.CLIENT_ID_ATTRIBUTE);
            String path = request.getRequestURI().substring(request.getContextPath().length());
            writer.write(clientId instanceof Long id ? id : null, request.getMethod(), path, status,
                    request.getRemoteAddr(), (System.nanoTime() - started) / 1_000_000);
        }
    }
}
