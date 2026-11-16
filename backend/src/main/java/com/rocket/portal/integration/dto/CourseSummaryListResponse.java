package com.rocket.portal.integration.dto;

import java.util.List;

/** 여러 과정 요약 (GET /api/integration/courses/summary). 목록 모양 { items } 는 명세서 제안 */
public record CourseSummaryListResponse(List<CourseSummaryResponse> items) {
}
