package com.rocket.portal.integration.dto;

import java.time.OffsetDateTime;

/**
 * 연동 API 호출 기록 한 건 (GET /api/admin/api-clients/logs).
 *
 * @param clientId   토큰 ID (명세서에 없는 추가 필드). 토큰이 없거나 틀린 호출은 null
 * @param clientName 토큰 이름. 토큰이 없거나 틀린 호출은 null
 * @param path       context-path 뒤 경로 (쿼리 문자열 제외)
 */
public record ApiCallLogResponse(long id, Long clientId, String clientName, OffsetDateTime at, String method,
                                 String path, int statusCode) {
}
