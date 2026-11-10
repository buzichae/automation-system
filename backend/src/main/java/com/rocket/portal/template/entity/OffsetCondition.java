package com.rocket.portal.template.entity;

/**
 * 오프셋 적용 조건 (task_template_offset.condition_type).
 * <pre>
 * DEFAULT      condition_value ''               기본값 (CSV offset)
 * LENGTH_TYPE  condition_value 'LONG'·'SHORT'   과정 길이별 (CSV offset_long·offset_short)
 * </pre>
 */
public enum OffsetCondition {
    DEFAULT,
    LENGTH_TYPE
}
