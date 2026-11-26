package com.rocket.portal.template.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * 템플릿 수정 응답 = 템플릿 항목 + affected (질의응답 23번).
 *
 * @param affected 이번 수정으로 다시 계산된 미완료 할 일 수, 새로 확인 필요가 된 완료 할 일 수
 */
public record TemplateUpdateResponse(@JsonUnwrapped TemplateResponse template, Affected affected) {

    public record Affected(int recalculatedCount, int needsAttentionCount) {
    }
}
