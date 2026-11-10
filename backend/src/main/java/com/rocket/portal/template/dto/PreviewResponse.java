package com.rocket.portal.template.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rocket.portal.schedule.DueDate;

import java.time.LocalDate;

/** 마감 미리보기 결과. 오프셋이 없는 칸(또는 상시 업무)은 null */
public record PreviewResponse(
        @JsonProperty("default") Due defaultDue,
        @JsonProperty("long") Due longDue,
        @JsonProperty("short") Due shortDue
) {

    /**
     * @param rawDate     계산일 (기준일 + 오프셋)
     * @param shiftReason 당긴 사유 (계산일의 사유), 안 당겼으면 null
     */
    public record Due(LocalDate dueDate, LocalDate rawDate, String shiftReason) {

        public static Due of(DueDate d) {
            return new Due(d.dueDate(), d.calculatedDate(), d.shiftReason());
        }
    }
}
