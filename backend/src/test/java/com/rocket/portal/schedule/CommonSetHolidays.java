package com.rocket.portal.schedule;

import java.time.LocalDate;
import java.util.Map;

/**
 * 공통 테스트 세트 R/M 의 공휴일.
 * 세트 규칙: 이 5일만 공휴일로 주입하고, 그 외는 토·일만 쉬는 날.
 * 이름은 당긴 사유 확인용으로 붙인 것이며 날짜는 세트 그대로.
 */
final class CommonSetHolidays {

    static final String GAECHEONJEOL = "개천절";
    static final String SUBSTITUTE_GAECHEONJEOL = "대체공휴일(개천절)";
    static final String HANGEUL_DAY = "한글날";
    static final String CHRISTMAS = "성탄절";
    static final String NEW_YEAR = "신정";

    static final Map<LocalDate, String> HOLIDAYS = Map.of(
            LocalDate.of(2026, 10, 3), GAECHEONJEOL,
            LocalDate.of(2026, 10, 5), SUBSTITUTE_GAECHEONJEOL,
            LocalDate.of(2026, 10, 9), HANGEUL_DAY,
            LocalDate.of(2026, 12, 25), CHRISTMAS,
            LocalDate.of(2027, 1, 1), NEW_YEAR
    );

    private CommonSetHolidays() {
    }
}
