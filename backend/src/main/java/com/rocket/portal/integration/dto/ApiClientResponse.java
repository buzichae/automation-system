package com.rocket.portal.integration.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 서비스 토큰 한 건 (목록). 토큰 원문은 없다.
 *
 * @param businesses 허용 사업 이름 (빈 배열 = 모든 사업)
 * @param status     ACTIVE · REVOKED
 */
public record ApiClientResponse(long id, String name, String scope, List<String> businesses,
                                OffsetDateTime createdAt, OffsetDateTime lastUsedAt, String status) {
}
