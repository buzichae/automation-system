package com.rocket.portal.course.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** 일정 변경 미리보기 요청. 저장하지 않는다 */
public record ReschedulePreviewRequest(
        @NotNull(message = "바꿀 시작일을 입력해 주세요.") LocalDate startDate,
        @NotNull(message = "바꿀 종료일을 입력해 주세요.") LocalDate endDate
) {
}
