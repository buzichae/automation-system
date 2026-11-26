package com.rocket.portal.template.entity;

import com.rocket.portal.course.entity.LengthType;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 템플릿 오프셋 한 줄 (task_template_offset). 템플릿과 함께 저장·교체된다.
 * 기준일 + 오프셋(달력 일수) = 계산일. 음수면 기준일 전.
 */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TemplateOffset {

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_type", nullable = false)
    private OffsetCondition conditionType;

    /** DEFAULT 는 '', LENGTH_TYPE 은 'LONG'·'SHORT' (ck_offset_condition) */
    @Column(name = "condition_value", nullable = false)
    private String conditionValue;

    @Column(name = "offset_days", nullable = false)
    private int offsetDays;

    private TemplateOffset(OffsetCondition conditionType, String conditionValue, int offsetDays) {
        this.conditionType = conditionType;
        this.conditionValue = conditionValue;
        this.offsetDays = offsetDays;
    }

    public static TemplateOffset defaultOf(int days) {
        return new TemplateOffset(OffsetCondition.DEFAULT, "", days);
    }

    public static TemplateOffset lengthOf(LengthType lengthType, int days) {
        return new TemplateOffset(OffsetCondition.LENGTH_TYPE, lengthType.name(), days);
    }
}
