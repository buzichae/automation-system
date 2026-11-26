package com.rocket.portal.schedule;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 운영 측 공통 테스트 세트 M — 월 주기 (주기 자체는 당기지 않음).
 * 기대값은 세트 그대로이며 고치지 않는다.
 */
class MonthlyCycleCalculatorTest {

    /**
     * M01~M04. 주기 목록은 "시작~종료" 를 ; 로 이은 문자열.
     */
    @ParameterizedTest(name = "{0}: {1} ~ {2} → {3}")
    @CsvSource(delimiter = '|', value = {
            "M01 | 2026-10-22 | 2027-01-15 | 2026-10-22~2026-11-21;2026-11-22~2026-12-21;2026-12-22~2027-01-15",
            "M02 | 2027-01-31 | 2027-05-15 | 2027-01-31~2027-02-28;2027-03-01~2027-03-31;2027-04-01~2027-04-30;2027-05-01~2027-05-15",
            "M03 | 2028-01-30 | 2028-04-10 | 2028-01-30~2028-02-29;2028-03-01~2028-03-31;2028-04-01~2028-04-10",
            "M04 | 2026-12-15 | 2027-02-20 | 2026-12-15~2027-01-14;2027-01-15~2027-02-14;2027-02-15~2027-02-20",
    })
    void commonSetM(String id, LocalDate start, LocalDate end, String expected) {
        List<MonthlyCycle> cycles = MonthlyCycleCalculator.cycles(start, end);

        List<String> actual = cycles.stream().map(c -> c.startDate() + "~" + c.endDate()).toList();
        assertThat(actual).as(id).containsExactly(expected.split(";"));
        // 회차 번호는 1부터 차례로
        assertThat(cycles).extracting(MonthlyCycle::cycleNo)
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, cycles.size()).boxed().toList());
    }

    @Test
    @DisplayName("M05: M01 첫 주기 종료일 + 오프셋 0 → 주기 종료일은 11/21 그대로, 마감은 11/20 (토요일 당김)")
    void commonSetM05() {
        MonthlyCycle first = MonthlyCycleCalculator.cycles(LocalDate.of(2026, 10, 22), LocalDate.of(2027, 1, 15)).getFirst();
        BusinessDayCalculator calculator = new BusinessDayCalculator(CommonSetHolidays.HOLIDAYS);

        DueDate due = calculator.calculate(first.endDate(), 0);

        assertThat(first.endDate()).isEqualTo(LocalDate.of(2026, 11, 21));      // 주기는 당기지 않음
        assertThat(due.calculatedDate()).isEqualTo(LocalDate.of(2026, 11, 21));
        assertThat(due.dueDate()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(due.shiftReason()).isEqualTo("토요일");
    }

    @ParameterizedTest(name = "주기 시작 {0} → 종료 {1}")
    @CsvSource({
            "2026-03-31, 2026-04-30",   // 4/31 없음 → 4월 말일
            "2027-01-29, 2027-02-28",   // 평년 2/29 없음 → 2월 말일
            "2028-01-29, 2028-02-28",   // 윤년 2/29 있음 → 하루 전 2/28
            "2026-12-31, 2027-01-30",   // 해 넘김
            "2026-01-01, 2026-01-31",
    })
    @DisplayName("주기 종료일: 다음 달 같은 날 하루 전, 없으면 다음 달 말일")
    void cycleEndOf(LocalDate cycleStart, LocalDate expectedEnd) {
        assertThat(MonthlyCycleCalculator.cycleEndOf(cycleStart)).isEqualTo(expectedEnd);
    }

    @Test
    @DisplayName("과정이 한 달보다 짧으면 주기 1개, 과정 종료일까지")
    void shorterThanOneMonth() {
        assertThat(MonthlyCycleCalculator.cycles(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 20)))
                .containsExactly(new MonthlyCycle(1, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 20)));
    }

    @Test
    @DisplayName("과정 종료일이 주기 종료일과 같으면 마지막 주기가 딱 맞게 끝난다")
    void endsExactlyOnCycleEnd() {
        assertThat(MonthlyCycleCalculator.cycles(LocalDate.of(2026, 10, 22), LocalDate.of(2026, 12, 21)))
                .extracting(MonthlyCycle::endDate)
                .containsExactly(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 12, 21));
    }

    @Test
    @DisplayName("종료일이 시작일보다 빠르면 오류")
    void endBeforeStart() {
        assertThatThrownBy(() -> MonthlyCycleCalculator.cycles(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
