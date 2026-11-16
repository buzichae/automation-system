package com.rocket.portal.integration.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.integration.dto.ApiCallLogResponse;
import com.rocket.portal.integration.dto.ApiClientRequest;
import com.rocket.portal.integration.dto.ApiClientResponse;
import com.rocket.portal.integration.dto.IssuedApiClientResponse;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 서비스 토큰 발급·목록·폐기·호출 기록 (08-admin-system.md /api/admin/api-clients, 기능 F25). 관리자 전용.
 * <p>
 * TODO(추후 논의): 명세서에 없어 정한 것
 * <ul>
 *   <li>이름은 앞뒤 공백 제거·100자 이하, 같은 이름도 허용 (토큰 앞자리로 구분)</li>
 *   <li>허용 사업은 이름으로 받고 없는 이름이면 400. 사용 안 함 사업도 허용 (과정이 남아 있을 수 있음)</li>
 *   <li>이미 폐기한 토큰을 다시 폐기해도 204 (바뀌는 것 없음, 감사 로그도 안 남김)</li>
 *   <li>목록은 발급 최신순, 폐기한 토큰도 REVOKED 로 남음</li>
 *   <li>호출 기록은 최신순, from·to 는 KST 날짜 양 끝 포함, 토큰 없음·틀림 호출(clientId null)도 나옴</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ApiClientService {

    static final String SCOPE_READ = "READ";
    static final String SCOPE_WRITE = "WRITE";
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_PAGE_SIZE = 100;
    private static final String AUDIT_TARGET = "API_CLIENT";

    private final JdbcClient jdbc;
    private final AuditLogger audit;
    private final Clock clock;

    private record Row(long id, String name, String scope, OffsetDateTime createdAt, OffsetDateTime lastUsedAt,
                       boolean revoked) {
    }

    // ------------------------------------------------------------------ 발급

    @Transactional
    public IssuedApiClientResponse issue(CurrentUser admin, ApiClientRequest req) {
        RolePolicy.requireAdmin(admin);
        if (req == null) {
            throw invalid("요청 본문이 필요합니다.");
        }
        String name = req.name() == null ? "" : req.name().strip();
        if (name.isEmpty()) {
            throw invalid("이름(name)을 입력해 주세요.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw invalid("이름은 " + MAX_NAME_LENGTH + "자 이하로 입력해 주세요.");
        }
        String scope = req.scope() == null ? "" : req.scope().strip().toUpperCase();
        if (!SCOPE_READ.equals(scope) && !SCOPE_WRITE.equals(scope)) {
            throw invalid("권한(scope)은 READ 또는 WRITE 여야 합니다.");
        }
        Map<String, Long> businesses = businessIds(req.businesses());

        String token = ServiceTokens.generate();
        OffsetDateTime now = OffsetDateTime.now(clock);
        long id = jdbc.sql("""
                        INSERT INTO api_client (name, token_hash, token_prefix, permission, issued_by, issued_at)
                        VALUES (:name, :hash, :prefix, :scope, :by, :at) RETURNING id""")
                .param("name", name)
                .param("hash", ServiceTokens.hash(token))
                .param("prefix", ServiceTokens.shownPrefix(token))
                .param("scope", scope)
                .param("by", admin.id())
                .param("at", now)
                .query(Long.class).single();
        for (Long businessId : businesses.values()) {
            jdbc.sql("INSERT INTO api_client_business (api_client_id, business_id) VALUES (:id, :b)")
                    .param("id", id).param("b", businessId).update();
        }

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("name", name);
        changes.put("scope", scope);
        changes.put("businesses", List.copyOf(businesses.keySet()));
        changes.put("tokenPrefix", ServiceTokens.shownPrefix(token));
        audit.log(AuditAction.API_CLIENT_ISSUE, AUDIT_TARGET, id, admin.id(), changes);

        ApiClientResponse saved = toResponse(load(id), businessNames(List.of(id)));
        return new IssuedApiClientResponse(saved.id(), saved.name(), saved.scope(), saved.businesses(),
                saved.createdAt(), saved.lastUsedAt(), saved.status(), token);
    }

    /** 이름 → ID (요청 순서, 중복 제거). 없는 이름이면 400 */
    private Map<String, Long> businessIds(List<String> names) {
        Map<String, Long> result = new LinkedHashMap<>();
        if (names == null || names.isEmpty()) {
            return result;
        }
        Set<String> wanted = new LinkedHashSet<>();
        for (String n : names) {
            if (n == null || n.isBlank()) {
                throw invalid("허용 사업(businesses)에 빈 이름은 넣을 수 없습니다.");
            }
            wanted.add(n.strip());
        }
        Map<String, Long> known = new HashMap<>();
        jdbc.sql("SELECT id, name FROM business WHERE name IN (:names)").param("names", wanted)
                .query((rs, n) -> known.put(rs.getString("name"), rs.getLong("id"))).list();
        for (String n : wanted) {
            Long id = known.get(n);
            if (id == null) {
                throw invalid("사업 「" + n + "」을(를) 찾을 수 없습니다.");
            }
            result.put(n, id);
        }
        return result;
    }

    // ------------------------------------------------------------------ 목록

    @Transactional(readOnly = true)
    public PageResponse<ApiClientResponse> list(CurrentUser admin, int page, int size) {
        RolePolicy.requireAdmin(admin);
        checkPage(page, size);
        long total = jdbc.sql("SELECT count(*) FROM api_client").query(Long.class).single();
        List<Row> rows = jdbc.sql(SELECT_SQL + " ORDER BY issued_at DESC, id DESC LIMIT :limit OFFSET :offset")
                .param("limit", size).param("offset", (long) (page - 1) * size)
                .query(ApiClientService::row).list();
        Map<Long, List<String>> names = businessNames(rows.stream().map(Row::id).toList());
        return new PageResponse<>(rows.stream().map(r -> toResponse(r, names)).toList(), page, size, total);
    }

    // ------------------------------------------------------------------ 폐기

    /** 폐기한 토큰으로 연동 API 를 부르면 401 (P04). 기록은 지우지 않는다 */
    @Transactional
    public void revoke(CurrentUser admin, long id) {
        RolePolicy.requireAdmin(admin);
        Boolean revoked = jdbc.sql("SELECT is_revoked FROM api_client WHERE id = :id FOR UPDATE")
                .param("id", id).query(Boolean.class).optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "토큰을 찾을 수 없습니다."));
        if (revoked) {
            return;
        }
        jdbc.sql("UPDATE api_client SET is_revoked = true, revoked_by = :by, revoked_at = :at WHERE id = :id")
                .param("by", admin.id()).param("at", OffsetDateTime.now(clock)).param("id", id).update();
        audit.log(AuditAction.API_CLIENT_REVOKE, AUDIT_TARGET, id, admin.id(), Map.of());
    }

    // ------------------------------------------------------------------ 호출 기록

    @Transactional(readOnly = true)
    public PageResponse<ApiCallLogResponse> logs(CurrentUser admin, Long clientId, LocalDate from, LocalDate to,
                                                 int page, int size) {
        RolePolicy.requireAdmin(admin);
        checkPage(page, size);
        if (from != null && to != null && to.isBefore(from)) {
            throw invalid("to 는 from 보다 빠를 수 없습니다.");
        }
        StringBuilder where = new StringBuilder(" WHERE true");
        Map<String, Object> params = new HashMap<>();
        if (clientId != null) {
            where.append(" AND l.api_client_id = :clientId");
            params.put("clientId", clientId);
        }
        if (from != null) {
            where.append(" AND l.called_at >= :from");
            params.put("from", from.atStartOfDay(ClockConfig.KST).toOffsetDateTime());
        }
        if (to != null) {
            where.append(" AND l.called_at < :toExclusive");
            params.put("toExclusive", to.plusDays(1).atStartOfDay(ClockConfig.KST).toOffsetDateTime());
        }
        long total = jdbc.sql("SELECT count(*) FROM api_call_log l" + where).params(params).query(Long.class).single();
        List<ApiCallLogResponse> items = jdbc.sql("""
                        SELECT l.id, l.api_client_id, c.name, l.called_at, l.method, l.path, l.status_code
                          FROM api_call_log l
                          LEFT JOIN api_client c ON c.id = l.api_client_id""" + where
                        + " ORDER BY l.called_at DESC, l.id DESC LIMIT :limit OFFSET :offset")
                .params(params).param("limit", size).param("offset", (long) (page - 1) * size)
                .query((rs, n) -> new ApiCallLogResponse(rs.getLong("id"),
                        rs.getObject("api_client_id") == null ? null : rs.getLong("api_client_id"),
                        rs.getString("name"), kst(rs.getObject("called_at", OffsetDateTime.class)),
                        rs.getString("method"), rs.getString("path"), rs.getInt("status_code")))
                .list();
        return new PageResponse<>(items, page, size, total);
    }

    // ------------------------------------------------------------------ 도우미

    private static final String SELECT_SQL =
            "SELECT id, name, permission, issued_at, last_used_at, is_revoked FROM api_client";

    private Row load(long id) {
        return jdbc.sql(SELECT_SQL + " WHERE id = :id").param("id", id).query(ApiClientService::row).single();
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getLong("id"), rs.getString("name"), rs.getString("permission"),
                kst(rs.getObject("issued_at", OffsetDateTime.class)),
                kst(rs.getObject("last_used_at", OffsetDateTime.class)), rs.getBoolean("is_revoked"));
    }

    /** 토큰별 허용 사업 이름 (사업 순서). 없으면 빈 목록 = 모든 사업 */
    private Map<Long, List<String>> businessNames(List<Long> ids) {
        Map<Long, List<String>> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        SELECT ab.api_client_id, b.name FROM api_client_business ab
                          JOIN business b ON b.id = ab.business_id
                         WHERE ab.api_client_id IN (:ids) ORDER BY b.sort_order, b.id""")
                .param("ids", ids)
                .query((rs, n) -> result.computeIfAbsent(rs.getLong("api_client_id"), k -> new ArrayList<>())
                        .add(rs.getString("name")))
                .list();
        return result;
    }

    private static ApiClientResponse toResponse(Row r, Map<Long, List<String>> names) {
        return new ApiClientResponse(r.id(), r.name(), r.scope(), List.copyOf(names.getOrDefault(r.id(), List.of())),
                r.createdAt(), r.lastUsedAt(), r.revoked() ? "REVOKED" : "ACTIVE");
    }

    private static OffsetDateTime kst(OffsetDateTime t) {
        return t == null ? null : t.atZoneSameInstant(ClockConfig.KST).toOffsetDateTime();
    }

    private static void checkPage(int page, int size) {
        if (page < 1) {
            throw invalid("page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw invalid("size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
