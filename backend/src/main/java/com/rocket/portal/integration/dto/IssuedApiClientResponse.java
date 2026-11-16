package com.rocket.portal.integration.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** 발급 응답. token(원문)은 이 응답에서 한 번만 보여 주고 서버에는 해시만 남는다 */
public record IssuedApiClientResponse(long id, String name, String scope, List<String> businesses,
                                      OffsetDateTime createdAt, OffsetDateTime lastUsedAt, String status,
                                      String token) {
}
