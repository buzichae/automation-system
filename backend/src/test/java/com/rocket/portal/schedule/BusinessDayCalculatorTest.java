package com.rocket.portal.schedule;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static com.rocket.portal.schedule.CommonSetHolidays.CHRISTMAS;
import static com.rocket.portal.schedule.CommonSetHolidays.GAECHEONJEOL;
import static com.rocket.portal.schedule.CommonSetHolidays.HANGEUL_DAY;
import static com.rocket.portal.schedule.CommonSetHolidays.NEW_YEAR;
import static com.rocket.portal.schedule.CommonSetHolidays.SUBSTITUTE_GAECHEONJEOL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 운영 측 공통 테스트 세트 R — 마감 계산.
 * 기대값(계산일·마감일·당긴 사유 종류)은 세트 그대로이며 고치지 않는다.
 * 세트의 「공휴일」은 주입한 공휴일 이름으로, 「없음」은 null 로 확인한다.
 */
class BusinessDayCalculatorTest {

    private final BusinessDayCalculator calculator = new BusinessDayCalculator(CommonSetHolidays.HOLIDAYS);

    @ParameterizedTest(name = "{0}: 기준일 {1} + 오프셋 {2} → 계산일 {3}, 마감일 {4}, 사유 {5}")
    @CsvSource(nullValues = "없음", value = {
            // 번호, 기준일,     오프셋, 계산일,     마감일,     당긴 사유
            "R01, 2026-10-14,    0, 2026-10-14, 2026-10-14, 없음",
            "R02, 2026-10-20,   -3, 2026-10-17, 2026-10-16, 토요일",
            "R03, 2026-10-12,   -7, 2026-10-05, 2026-10-02, " + SUBSTITUTE_GAECHEONJEOL,  // 공휴일, 이어서 주말과 공휴일
            "R04, 2026-10-16,   -7, 2026-10-09, 2026-10-08, " + HANGEUL_DAY,              // 공휴일
            "R05, 2026-10-03,    0, 2026-10-03, 2026-10-02, " + GAECHEONJEOL,             // 공휴일(토요일)
            "R06, 2026-11-30,  -28, 2026-11-02, 2026-11-02, 없음",
            "R07, 2026-11-30,    6, 2026-12-06, 2026-12-04, 일요일",
            "R08, 2026-12-24,    1, 2026-12-25, 2026-12-24, " + CHRISTMAS,                // 공휴일
            "R09, 2026-12-31,    1, 2027-01-01, 2026-12-31, " + NEW_YEAR,                 // 해가 바뀌어도 전 영업일
            "R10, 2026-12-21,   10, 2026-12-31, 2026-12-31, 없음",
            "R11, 2026-11-27,  212, 2027-06-27, 2027-06-25, 일요일",
    })
    void commonSetR(String id, LocalDate base, int offset, LocalDate calculated, LocalDate due, String reason) {
        DueDate result = calculator.calculate(base, offset);

        assertThat(result.calculatedDate()).as(id + " 계산일").isEqualTo(calculated);
        assertThat(result.dueDate()).as(id + " 마감일").isEqualTo(due);
        assertThat(result.shiftReason()).as(id + " 당긴 사유").isEqualTo(reason);
        assertThat(result.shifted()).as(id + " 당김 여부").isEqualTo(reason != null);
    }

    @Test
    @DisplayName("R03 상세: 10/05 공휴일 → 10/04 일요일 → 10/03 토요일·공휴일 → 10/02 금요일까지 계속 당긴다")
    void consecutiveHolidays() {
        assertThat(calculator.isBusinessDay(LocalDate.of(2026, 10, 5))).isFalse();
        assertThat(calculator.isBusinessDay(LocalDate.of(2026, 10, 4))).isFalse();
        assertThat(calculator.isBusinessDay(LocalDate.of(2026, 10, 3))).isFalse();
        assertThat(calculator.previousOrSameBusinessDay(LocalDate.of(2026, 10, 5))).isEqualTo(LocalDate.of(2026, 10, 2));
    }

    @Test
    @DisplayName("주말과 겹친 공휴일은 공휴일 이름을 사유로 쓴다")
    void holidayOnWeekendUsesHolidayName() {
        assertThat(calculator.nonBusinessReason(LocalDate.of(2026, 10, 3))).isEqualTo(GAECHEONJEOL);
        assertThat(calculator.nonBusinessReason(LocalDate.of(2026, 10, 4))).isEqualTo("일요일");
        assertThat(calculator.nonBusinessReason(LocalDate.of(2026, 10, 2))).isNull();
    }

    @Test
    @DisplayName("회사 휴무일도 공휴일처럼 당긴다")
    void companyHoliday() {
        Map<LocalDate, String> holidays = new HashMap<>(CommonSetHolidays.HOLIDAYS);
        holidays.put(LocalDate.of(2027, 4, 2), "회사 휴무일");   // 금요일
        BusinessDayCalculator withCompanyHoliday = new BusinessDayCalculator(holidays);

        DueDate result = withCompanyHoliday.calculate(LocalDate.of(2027, 4, 2), 0);

        assertThat(result.dueDate()).isEqualTo(LocalDate.of(2027, 4, 1));
        assertThat(result.shiftReason()).isEqualTo("회사 휴무일");
    }

    @Test
    @DisplayName("공휴일 목록이 바뀌면 새 계산기로 다시 계산한다 (임시공휴일 추가)")
    void recalculateWithNewHolidays() {
        LocalDate base = LocalDate.of(2026, 11, 13);   // 금요일
        assertThat(calculator.calculate(base, 0).dueDate()).isEqualTo(base);

        Map<LocalDate, String> updated = new HashMap<>(CommonSetHolidays.HOLIDAYS);
        updated.put(base, "임시공휴일");
        assertThat(new BusinessDayCalculator(updated).calculate(base, 0).dueDate()).isEqualTo(LocalDate.of(2026, 11, 12));
    }

    @Test
    @DisplayName("공휴일이 없어도 토·일은 당긴다")
    void noHolidays() {
        BusinessDayCalculator weekendsOnly = new BusinessDayCalculator(Map.of());

        assertThat(weekendsOnly.calculate(LocalDate.of(2026, 10, 3), 0).dueDate()).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(weekendsOnly.calculate(LocalDate.of(2026, 10, 3), 0).shiftReason()).isEqualTo("토요일");
    }

    @Test
    @DisplayName("영업일을 찾을 수 없을 만큼 공휴일이 이어지면 끝없이 돌지 않고 오류")
    void guardAgainstEndlessLoop() {
        Map<LocalDate, String> everyDay = new HashMap<>();
        LocalDate d = LocalDate.of(2025, 1, 1);
        for (int i = 0; i < 800; i++) {
            everyDay.put(d.plusDays(i), "휴일");
        }
        BusinessDayCalculator broken = new BusinessDayCalculator(everyDay);

        assertThatThrownBy(() -> broken.calculate(LocalDate.of(2026, 12, 31), 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("영업일을 찾을 수 없습니다");
    }

    @Test
    @DisplayName("기준일이 없으면 오류")
    void nullBaseDate() {
        assertThatThrownBy(() -> calculator.calculate(null, 0)).isInstanceOf(NullPointerException.class);
    }
}
