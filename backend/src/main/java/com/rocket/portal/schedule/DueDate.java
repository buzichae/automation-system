package com.rocket.portal.schedule;

import java.time.LocalDate;

/**
 * 마감 계산 결과.
 *
 * @param calculatedDate 계산일(rawDate) = 기준일 + 오프셋. task.calculated_date
 * @param dueDate        마감일. 계산일이 쉬는 날이면 앞쪽 영업일로 당긴 날. task.due_date
 * @param shiftReason    당긴 사유 = <b>계산일의</b> 사유 (공휴일 이름 또는 "토요일"/"일요일").
 *                       당기지 않았으면 null. task.shift_reason, API shiftReason
 */
public record DueDate(LocalDate calculatedDate, LocalDate dueDate, String shiftReason) {

    public boolean shifted() {
        return !calculatedDate.equals(dueDate);
    }
}
