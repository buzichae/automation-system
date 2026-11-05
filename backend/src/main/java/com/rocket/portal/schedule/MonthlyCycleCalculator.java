package com.rocket.portal.schedule;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 월 주기 계산. DB·Spring 의존 없는 순수 클래스.
 *
 * 규칙 (노션 명세서 · 공통 테스트 M01~M05)
 * - 과정 시작일부터 1개월 단위로 나눈다.
 * - 주기 종료일 = 그 주기 시작일의 1개월 뒤 같은 날짜의 <b>하루 전</b>.
 *   그 날짜가 다음 달에 없으면(예: 1/31 → 2/31) <b>그 달 말일</b>.
 *   예) 1/31 시작 → 1/31~2/28, 3/1~3/31, 4/1~4/30 (3/1~3/30 이 아님)
 * - 다음 주기는 직전 종료일 다음 날부터. 마지막 주기는 과정 종료일까지.
 * - 주기 자체는 영업일로 당기지 않는다. 그 주기 할 일의 마감만 {@link BusinessDayCalculator} 로 당긴다 (M05).
 */
public final class MonthlyCycleCalculator {

    private MonthlyCycleCalculator() {
    }

    public static List<MonthlyCycle> cycles(LocalDate courseStart, LocalDate courseEnd) {
        Objects.requireNonNull(courseStart, "시작일이 없습니다");
        Objects.requireNonNull(courseEnd, "종료일이 없습니다");
        if (courseEnd.isBefore(courseStart)) {
            throw new IllegalArgumentException("종료일이 시작일보다 빠릅니다: " + courseStart + " ~ " + courseEnd);
        }

        List<MonthlyCycle> cycles = new ArrayList<>();
        LocalDate cycleStart = courseStart;
        int cycleNo = 1;
        while (!cycleStart.isAfter(courseEnd)) {
            LocalDate cycleEnd = cycleEndOf(cycleStart);
            if (cycleEnd.isAfter(courseEnd)) {
                cycleEnd = courseEnd;   // 마지막 주기는 과정 종료일까지
            }
            cycles.add(new MonthlyCycle(cycleNo++, cycleStart, cycleEnd));
            cycleStart = cycleEnd.plusDays(1);
        }
        return cycles;
    }

    /**
     * 주기 시작일 하나에 대한 종료일 (과정 종료일로 자르기 전).
     * 다음 달에 같은 날짜가 있으면 그 하루 전, 없으면 다음 달 말일.
     */
    static LocalDate cycleEndOf(LocalDate cycleStart) {
        YearMonth nextMonth = YearMonth.from(cycleStart).plusMonths(1);
        int day = cycleStart.getDayOfMonth();
        if (day > nextMonth.lengthOfMonth()) {
            return nextMonth.atEndOfMonth();
        }
        return nextMonth.atDay(day).minusDays(1);
    }
}
