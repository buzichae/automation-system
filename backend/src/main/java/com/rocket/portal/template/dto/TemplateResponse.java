package com.rocket.portal.template.dto;

import com.rocket.portal.template.entity.BaseDateType;

import java.util.List;

/**
 * 템플릿 항목 (05-admin-courses.md). 사업·영역은 이름으로 준다.
 * active 는 명세서에 없어 추가 (사용 안 함 항목도 목록에 보여 주고 다시 켤 수 있게)
 */
public record TemplateResponse(
        Long id,
        String templateKey,
        String business,
        String name,
        String stage,
        String area,
        List<String> tags,
        BaseDateType baseDate,
        OffsetsDto offsets,
        String performer,
        String system,
        Long documentId,
        boolean needsReview,
        boolean active
) {
}
