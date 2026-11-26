package com.rocket.portal.course.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 과정 일정·배정 변경 (05-admin-courses.md PATCH /api/admin/courses/{id}). 바꿀 것만 보낸다.
 *
 * @param startDate 시작일 (관리자만)
 * @param endDate   종료일 (관리자만)
 * @param assignees 보낸 영역만 그 목록으로 통째로 바꾼다. 빈 배열이면 그 영역 미배정. 보내지 않은 영역은 그대로
 */
public record CourseUpdateRequest(
        LocalDate startDate,
        LocalDate endDate,
        Map<String, List<String>> assignees
) {
}
