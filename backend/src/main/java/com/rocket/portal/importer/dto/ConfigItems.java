package com.rocket.portal.importer.dto;

import com.rocket.portal.template.dto.OffsetsDto;
import com.rocket.portal.template.entity.BaseDateType;

import java.util.List;

/**
 * 설정 내보내기 파일의 항목 모양. 관리 API 응답과 같은 이름을 쓰고, 서버마다 다른 ID 는 넣지 않는다.
 * 같은 항목은 템플릿 = 사업 이름 + 템플릿 키, 사업·조직 단위 = 이름, 영역 = code 로 찾는다.
 */
public final class ConfigItems {

    private ConfigItems() {
    }

    /**
     * 템플릿 항목. 연결 문서(documentId)는 넣지 않는다 (v4 에서 문서는 NLP 원본이라 서버마다 ID 가 다름).
     * TODO(추후 논의): 템플릿 화면 순서(sort_order)는 수정 API 에 없어 옮기지 않음. 새로 추가된 항목은 사업의 맨 뒤
     */
    public record TemplateItem(String business, String templateKey, String name, String stage, String area,
                               List<String> tags, BaseDateType baseDate, OffsetsDto offsets, Boolean needsReview,
                               String performer, String system, Boolean active) {
    }

    public record BusinessItem(String name, Integer order, Boolean active) {
    }

    public record OrgUnitItem(String name, Integer order, Boolean active, Boolean isPublic) {
    }

    public record AreaItem(String code, String name, Integer order, Boolean canViewOtherAreas,
                           Boolean delegationEnabled, Boolean active) {
    }
}
