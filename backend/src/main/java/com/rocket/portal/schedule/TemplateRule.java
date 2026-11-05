package com.rocket.portal.schedule;

import com.rocket.portal.course.entity.LengthType;
import com.rocket.portal.template.entity.BaseDateType;

import java.util.Map;
import java.util.Objects;

/**
 * 할 일 생성에 필요한 템플릿 값만 모은 것 (task_template + task_template_offset).
 * DB 엔티티와 분리해 {@link TaskPlanner} 를 Spring·DB 없이 테스트할 수 있게 한다.
 *
 * @param templateId          task_template.id
 * @param areaId              담당 영역 (없을 수 있음) → task.area_id
 * @param baseDateType        기준일 종류
 * @param requiresLeaderCheck 리더 확인 대상 여부 → task.requires_leader_check
 * @param defaultOffset       기본 오프셋 (condition_type = DEFAULT). 상시 업무는 null
 * @param lengthTypeOffsets   길이 구분별 오프셋 (condition_type = LENGTH_TYPE). 없으면 빈 Map
 */
public record TemplateRule(
        long templateId,
        Long areaId,
        BaseDateType baseDateType,
        boolean requiresLeaderCheck,
        Integer defaultOffset,
        Map<LengthType, Integer> lengthTypeOffsets
) {

    public TemplateRule {
        Objects.requireNonNull(baseDateType, "기준일 종류가 없습니다");
        lengthTypeOffsets = lengthTypeOffsets == null ? Map.of() : Map.copyOf(lengthTypeOffsets);
    }

    /**
     * 과정 길이에 맞는 오프셋. 길이 구분별 값이 있으면 그것을, 없으면 기본값을 쓴다
     * (더미 팩 README: offset_long·offset_short 가 비어 있으면 offset).
     *
     * @throws IllegalStateException 상시가 아닌데 쓸 수 있는 오프셋이 하나도 없을 때
     */
    public int offsetFor(LengthType lengthType) {
        Integer byLength = lengthTypeOffsets.get(lengthType);
        if (byLength != null) {
            return byLength;
        }
        if (defaultOffset == null) {
            throw new IllegalStateException("템플릿 " + templateId + " 에 쓸 수 있는 오프셋이 없습니다 (" + lengthType + ")");
        }
        return defaultOffset;
    }
}
