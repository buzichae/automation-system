package com.rocket.portal.admin.service;

import com.rocket.portal.admin.dto.AuditLogResponse;
import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 감사 로그 조회 (08-admin-system.md GET /api/admin/audit, 기능 F19). 관리자 전용. 읽기만 한다.
 * <p>
 * 최신순(시각 내림차순, 같으면 ID 내림차순). 날짜는 KST 하루 단위로 양 끝 포함.
 * {@code detail} 은 대상 표의 지금 이름으로 만들고, 대상이 지워졌으면 기록에 남은 값으로 만든다.
 */
@Service
@RequiredArgsConstructor
public class AuditQueryService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    /** 대상 유형별로 사람이 읽을 글. 지워진 대상(실제 삭제한 과정 등)은 changes 의 값으로 */
    private static final String DETAIL_SQL = """
            CASE a.target_type
              WHEN 'COURSE' THEN COALESCE(c.external_key || ' ' || c.name,
                                          a.changes ->> 'externalKey' || COALESCE(' ' || (a.changes ->> 'name'), ''))
              WHEN 'TASK' THEN tc.name || ' · ' || tt.name
              WHEN 'TASK_TEMPLATE' THEN tpl.name
              WHEN 'USER' THEN tu.name || ' (' || tu.email || ')'
              WHEN 'BUSINESS' THEN b.name
              WHEN 'AREA' THEN ar.name
              WHEN 'ORG_UNIT' THEN o.name
              WHEN 'API_CLIENT' THEN ac.name
              WHEN 'IMPORT_JOB' THEN (a.changes ->> 'fileName') || ' · 추가 ' || COALESCE(a.changes ->> 'added', '0')
                                     || ' · 변경 ' || COALESCE(a.changes ->> 'changed', '0')
              WHEN 'HOLIDAY' THEN COALESCE((a.changes ->> 'date') || COALESCE(' ' || (a.changes ->> 'name'), ''),
                                          '공휴일 갱신 · 추가 ' || COALESCE(a.changes ->> 'added', '0')
                                          || ' · 삭제 ' || COALESCE(a.changes ->> 'removed', '0'))
            END""";

    private static final String FROM_SQL = """
             FROM audit_log a
             LEFT JOIN app_user u ON u.id = a.actor_id
             LEFT JOIN course c ON a.target_type = 'COURSE' AND c.id = a.target_id
             LEFT JOIN task t ON a.target_type = 'TASK' AND t.id = a.target_id
             LEFT JOIN course tc ON tc.id = t.course_id
             LEFT JOIN task_template tt ON tt.id = t.template_id
             LEFT JOIN task_template tpl ON a.target_type = 'TASK_TEMPLATE' AND tpl.id = a.target_id
             LEFT JOIN app_user tu ON a.target_type = 'USER' AND tu.id = a.target_id
             LEFT JOIN business b ON a.target_type = 'BUSINESS' AND b.id = a.target_id
             LEFT JOIN area ar ON a.target_type = 'AREA' AND ar.id = a.target_id
             LEFT JOIN org_unit o ON a.target_type = 'ORG_UNIT' AND o.id = a.target_id
             LEFT JOIN api_client ac ON a.target_type = 'API_CLIENT' AND ac.id = a.target_id
            """;

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> list(CurrentUser admin, LocalDate from, LocalDate to, String user,
                                               String action, int page, int size) {
        RolePolicy.requireAdmin(admin);
        if (page < 1) {
            throw invalid("page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw invalid("size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw invalid("from 이 to 보다 늦습니다.");
        }

        StringBuilder where = new StringBuilder(" WHERE TRUE");
        Map<String, Object> params = new HashMap<>();
        if (from != null) {
            where.append(" AND a.acted_at >= :from");
            params.put("from", from.atStartOfDay(ClockConfig.KST).toOffsetDateTime());
        }
        if (to != null) {
            where.append(" AND a.acted_at < :toExclusive");
            params.put("toExclusive", to.plusDays(1).atStartOfDay(ClockConfig.KST).toOffsetDateTime());
        }
        if (user != null && !user.isBlank()) {
            where.append(" AND lower(u.email) = :email");
            params.put("email", user.strip().toLowerCase());
        }
        if (action != null && !action.isBlank()) {
            String name = action.strip().toUpperCase();
            if (Arrays.stream(AuditAction.values()).noneMatch(a -> a.name().equals(name))) {
                throw invalid("알 수 없는 동작입니다: " + action.strip());
            }
            where.append(" AND a.action = :action");
            params.put("action", name);
        }

        long total = jdbc.sql("SELECT count(*)" + FROM_SQL + where).params(params).query(Long.class).single();
        List<AuditLogResponse> items = jdbc.sql("SELECT a.id, a.acted_at, a.action, a.target_type, a.target_id,"
                        + " a.changes::text AS changes, u.email, u.name, " + DETAIL_SQL + " AS detail"
                        + FROM_SQL + where + " ORDER BY a.acted_at DESC, a.id DESC LIMIT :limit OFFSET :offset")
                .params(params).param("limit", size).param("offset", (long) (page - 1) * size)
                .query((rs, n) -> new AuditLogResponse(
                        rs.getLong("id"),
                        rs.getObject("acted_at", OffsetDateTime.class).atZoneSameInstant(ClockConfig.KST).toOffsetDateTime(),
                        rs.getString("email") == null ? null
                                : new AuditLogResponse.Actor(rs.getString("email"), rs.getString("name")),
                        rs.getString("action"),
                        rs.getString("target_type"),
                        rs.getObject("target_id", Long.class),
                        rs.getString("detail"),
                        rs.getString("changes") == null ? null : jsonMapper.readValue(rs.getString("changes"), MAP)))
                .list();
        return new PageResponse<>(items, page, size, total);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
