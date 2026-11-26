package com.rocket.portal.schedule;

import java.time.LocalDate;

/**
 * 월 주기 하나.
 *
 * @param cycleNo   몇 번째 주기인지 (1부터). task.cycle_no 에 그대로 들어간다
 * @param startDate 주기 시작일 (task.cycle_start_date)
 * @param endDate   주기 종료일 (task.cycle_end_date). 월주기종료일 기준 템플릿의 기준일이 된다.
 *                  주말·공휴일이어도 <b>당기지 않는다</b> (M05)
 */
public record MonthlyCycle(int cycleNo, LocalDate startDate, LocalDate endDate) {
}
