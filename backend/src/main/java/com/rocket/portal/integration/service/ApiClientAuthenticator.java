package com.rocket.portal.integration.service;

import com.rocket.portal.security.ApiClientPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;

/**
 * Bearer 토큰 원문 → 토큰 주인. 폐기했거나 없는 토큰은 빈 값 (→ 401 INVALID_TOKEN, P04).
 * 찾으면 마지막 사용 시각을 바꾼다.
 */
@Component
@RequiredArgsConstructor
public class ApiClientAuthenticator {

    /** 원문 길이 상한 (이보다 길면 볼 필요 없이 틀린 토큰) */
    private static final int MAX_TOKEN_LENGTH = 200;

    private final JdbcClient jdbc;
    private final Clock clock;

    public Optional<ApiClientPrincipal> authenticate(String token) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            return Optional.empty();
        }
        record Found(long id, String name, String permission) {
        }
        Optional<Found> found = jdbc.sql("""
                        SELECT id, name, permission FROM api_client
                         WHERE token_hash = :hash AND NOT is_revoked""")
                .param("hash", ServiceTokens.hash(token))
                .query((rs, n) -> new Found(rs.getLong("id"), rs.getString("name"), rs.getString("permission")))
                .optional();
        return found.map(f -> {
            jdbc.sql("UPDATE api_client SET last_used_at = :now WHERE id = :id")
                    .param("now", OffsetDateTime.now(clock)).param("id", f.id()).update();
            Set<Long> businesses = Set.copyOf(jdbc.sql(
                            "SELECT business_id FROM api_client_business WHERE api_client_id = :id")
                    .param("id", f.id()).query(Long.class).list());
            return new ApiClientPrincipal(f.id(), f.name(), f.permission(), businesses);
        });
    }
}
