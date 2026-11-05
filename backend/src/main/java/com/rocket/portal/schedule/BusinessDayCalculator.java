package com.rocket.portal.schedule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/**
 * 마감일 계산과 영업일 당김. DB·Spring 의존 없는 순수 클래스.
 *
 * <pre>
 * 계산일(rawDate) = 기준일 + 오프셋(달력 일수, 음수 가능)
 * 마감일(dueDate) = 계산일이 토·일·공휴일(대체공휴일·회사 휴무일 포함)이면 영업일이 나올 때까지 하루씩 앞으로
 * 당긴 사유      = 계산일의 사유 (공휴일 이름 또는 "토요일"/"일요일"), 당기지 않았으면 null
 * </pre>
 *
 * - 연속 휴일(공휴일 → 주말 → 공휴일)도 반복문으로 계속 당긴다 (R03)
 * - 해가 바뀌어도 전 영업일 (R09)
 * - 공휴일 목록은 생성할 때 받는다. DB(holiday 테이블)에서 읽어 넘기는 쪽은 호출하는 서비스 책임.
 *   공휴일이 바뀌면(질의응답 25번) 새 목록으로 계산기를 다시 만들어 미완료 할 일을 재계산한다.
 */
public final class BusinessDayCalculator {

    static final String SATURDAY = "토요일";
    static final String SUNDAY = "일요일";

    /** 비정상 입력(모든 날이 휴일 등)으로 끝없이 도는 것을 막는 안전장치. 1년 넘게 쉬는 날은 없다. */
    private static final int MAX_SHIFT_DAYS = 366;

    private final Map<LocalDate, String> holidays;

    /**
     * @param holidays 날짜 → 공휴일 이름 (대체공휴일·회사 휴무일 포함)
     */
    public BusinessDayCalculator(Map<LocalDate, String> holidays) {
        this.holidays = Map.copyOf(Objects.requireNonNull(holidays, "공휴일 목록이 없습니다"));
    }

    /**
     * @param baseDate   기준일 (시작일 / 종료일 / 월 주기 종료일)
     * @param offsetDays 기준일에 더할 달력 일수 (음수 가능)
     */
    public DueDate calculate(LocalDate baseDate, int offsetDays) {
        Objects.requireNonNull(baseDate, "기준일이 없습니다");
        LocalDate calculated = baseDate.plusDays(offsetDays);
        LocalDate due = previousOrSameBusinessDay(calculated);
        String reason = due.equals(calculated) ? null : nonBusinessReason(calculated);
        return new DueDate(calculated, due, reason);
    }

    /** 그날이 영업일이면 그대로, 아니면 앞쪽으로 가장 가까운 영업일 */
    public LocalDate previousOrSameBusinessDay(LocalDate date) {
        LocalDate due = date;
        int guard = 0;
        while (!isBusinessDay(due)) {
            if (++guard > MAX_SHIFT_DAYS) {
                throw new IllegalStateException("영업일을 찾을 수 없습니다 (공휴일 목록 확인): " + date);
            }
            due = due.minusDays(1);
        }
        return due;
    }

    public boolean isBusinessDay(LocalDate date) {
        return nonBusinessReason(date) == null;
    }

    /**
     * 쉬는 날이면 그 이유, 영업일이면 null.
     * 공휴일이 주말과 겹치면 공휴일 이름을 쓴다 (R05: 2026-10-03 토요일 개천절 → 공휴일).
     */
    public String nonBusinessReason(LocalDate date) {
        String holiday = holidays.get(date);
        if (holiday != null) {
            return holiday;
        }
        DayOfWeek day = date.getDayOfWeek();
        if (day == DayOfWeek.SATURDAY) {
            return SATURDAY;
        }
        if (day == DayOfWeek.SUNDAY) {
            return SUNDAY;
        }
        return null;
    }
}
