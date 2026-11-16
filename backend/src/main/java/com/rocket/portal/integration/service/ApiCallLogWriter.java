package com.rocket.portal.integration.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;

/** 연동 API 호출 한 건을 api_call_log 에 남긴다 (명세서 F25 「호출 기록」). 실패해도 응답은 그대로 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiCallLogWriter {

    private static final int MAX_PATH_LENGTH = 500;
    private static final int MAX_IP_LENGTH = 45;

    private final JdbcClient jdbc;
    private final Clock clock;

    /** @param clientId 인증에 실패한 호출은 null */
    public void write(Long clientId, String method, String path, int status, String clientIp, long durationMs) {
        try {
            jdbc.sql("""
                            INSERT INTO api_call_log (api_client_id, method, path, status_code, client_ip, duration_ms, called_at)
                            VALUES (:client, :method, :path, :status, :ip, :duration, :at)""")
                    .param("client", clientId)
                    .param("method", cut(method, 10))
                    .param("path", cut(path, MAX_PATH_LENGTH))
                    .param("status", status)
                    .param("ip", cut(clientIp, MAX_IP_LENGTH))
                    .param("duration", (int) Math.min(durationMs, Integer.MAX_VALUE))
                    .param("at", OffsetDateTime.now(clock))
                    .update();
        } catch (RuntimeException e) {
            // 기록 실패로 연동 응답을 망치지 않는다 (토큰·경로 값은 로그에 남기지 않음)
            log.warn("연동 API 호출 기록을 남기지 못했습니다: {}", e.getClass().getSimpleName());
        }
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
