package com.rocket.portal.template.dto;

import com.rocket.portal.template.entity.BaseDateType;

import java.util.List;

/**
 * 템플릿 등록(POST)·수정(PATCH) 요청 (05-admin-courses.md). 수정은 바뀐 필드만 보낸다.
 * 필수 여부·길이는 서비스에서 등록·수정 결과(합친 값)를 기준으로 확인한다.
 *
 * @param business    사업 이름
 * @param area        영역 이름
 * @param needsReview 리더 확인 필요 (상시 업무는 켜도 확인 대상 아님)
 * @param system      관련 시스템 (task_template.system_name)
 * @param active      사용 여부. 수정(PATCH)에서만 쓴다 (false = 사용 안 함, 등록은 항상 사용)
 */
public record TemplateRequest(
        String business,
        String templateKey,
        String name,
        String stage,
        String area,
        List<String> tags,
        BaseDateType baseDate,
        OffsetsDto offsets,
        Boolean needsReview,
        Long documentId,
        String performer,
        String system,
        Boolean active
) {
}
