package com.rocket.portal.template.dto;

import com.rocket.portal.template.entity.BaseDateType;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * 마감 미리보기 요청. 저장하지 않는다.
 *
 * @param sampleDate 예시 기준일 (시작일·종료일·월 주기 종료일 자리에 넣을 날)
 */
public record PreviewRequest(
        @NotNull(message = "기준일 종류를 입력해 주세요.") BaseDateType baseDate,
        OffsetsDto offsets,
        @NotNull(message = "예시 기준일을 입력해 주세요.") LocalDate sampleDate
) {
}
