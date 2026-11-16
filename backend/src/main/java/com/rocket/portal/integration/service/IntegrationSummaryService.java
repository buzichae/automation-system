package com.rocket.portal.integration.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.integration.dto.CourseSummaryListResponse;
import com.rocket.portal.integration.dto.CourseSummaryResponse;
import com.rocket.portal.security.ApiClientPrincipal;
import com.rocket.portal.task.service.CourseSummaryReader;
import com.rocket.portal.task.service.CourseSummaryReader.Summary;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 연동 API 과정 요약 (08-admin-system.md GET /api/integration/courses/..., 기능 F25). 서비스 토큰 전용.
 * 토큰에 허용되지 않은 사업의 과정·보관된 과정은 없는 과정과 같게 404 (단건) / 빠짐 (목록).
 * <p>
 * TODO(추후 논의): 목록은 시작일·외부 키 순서. business 가 허용 밖이거나 없는 사업이면 빈 목록(400 아님).
 * from 은 종료일이 그날 이후(그날 포함)인 과정
 */
@Service
@RequiredArgsConstructor
public class IntegrationSummaryService {

    private final JdbcClient jdbc;
    private final CourseSummaryReader reader;

    private record Course(long id, String externalKey, long businessId) {
    }

    @Transactional(readOnly = true)
    public CourseSummaryResponse one(ApiClientPrincipal client, String externalKey) {
        Course course = jdbc.sql("""
                        SELECT id, external_key, business_id FROM course
                         WHERE external_key = :key AND deleted_at IS NULL""")
                .param("key", externalKey)
                .query((rs, n) -> new Course(rs.getLong("id"), rs.getString("external_key"), rs.getLong("business_id")))
                .optional()
                .filter(c -> client.allows(c.businessId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "과정을 찾을 수 없습니다."));
        return toResponse(course, reader.read(List.of(course.id())).get(course.id()));
    }

    @Transactional(readOnly = true)
    public CourseSummaryListResponse list(ApiClientPrincipal client, String business, LocalDate from) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.external_key, c.business_id FROM course c
                 WHERE c.deleted_at IS NULL""");
        Map<String, Object> params = new HashMap<>();
        if (!client.allowsAllBusinesses()) {
            sql.append(" AND c.business_id IN (:allowed)");
            params.put("allowed", client.businessIds());
        }
        if (business != null && !business.isBlank()) {
            sql.append(" AND c.business_id IN (SELECT id FROM business WHERE name = :business)");
            params.put("business", business.strip());
        }
        if (from != null) {
            sql.append(" AND c.end_date >= :from");
            params.put("from", from);
        }
        sql.append(" ORDER BY c.start_date, c.external_key");
        List<Course> courses = jdbc.sql(sql.toString()).params(params)
                .query((rs, n) -> new Course(rs.getLong("id"), rs.getString("external_key"), rs.getLong("business_id")))
                .list();
        Map<Long, Summary> summaries = reader.read(courses.stream().map(Course::id).toList());
        return new CourseSummaryListResponse(courses.stream().map(c -> toResponse(c, summaries.get(c.id()))).toList());
    }

    private static CourseSummaryResponse toResponse(Course c, Summary s) {
        CourseSummaryReader.Counts n = s.counts();
        CourseSummaryResponse.NextDue next = s.nextDue() == null ? null : new CourseSummaryResponse.NextDue(
                s.nextDue().title(), s.nextDue().dueDate(), s.nextDue().rawDate(), s.nextDue().shiftReason());
        return new CourseSummaryResponse(c.externalKey(), n.total(), n.done(), n.overdue(), n.dueSoon(),
                n.awaitingReview(), next, s.lastActivityAt());
    }
}
