package com.rocket.portal.schedule;

import com.rocket.portal.course.entity.LengthType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LengthTypeCalculatorTest {

    @ParameterizedTest(name = "{0} ~ {1} ({2}일) → {3}")
    @CsvSource({
            // 경계: 양 끝 포함 180일부터 장기
            "2027-01-01, 2027-06-28, 179, SHORT",
            "2027-01-01, 2027-06-29, 180, LONG",
            "2027-01-01, 2027-06-30, 181, LONG",
            // 시작일 = 종료일은 1일
            "2026-11-04, 2026-11-04, 1,   SHORT",
            // 더미 팩: CSV 는 「장기」지만 계산하면 단기 (C-0010~1, 173일)
            "2027-01-04, 2027-06-25, 173, SHORT",
            // 더미 팩: C-0001~3
            "2026-06-15, 2026-12-11, 180, LONG",
            // 윤년을 지나는 기간
            "2028-01-01, 2028-06-28, 180, LONG",
    })
    void lengthType(LocalDate start, LocalDate end, long days, LengthType expected) {
        assertThat(LengthTypeCalculator.days(start, end)).isEqualTo(days);
        assertThat(LengthTypeCalculator.of(start, end)).isEqualTo(expected);
    }

    @Test
    @DisplayName("종료일이 시작일보다 빠르면 오류")
    void endBeforeStart() {
        assertThatThrownBy(() -> LengthTypeCalculator.of(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("종료일이 시작일보다 빠릅니다");
    }

    @Test
    @DisplayName("날짜가 없으면 오류")
    void nullDate() {
        assertThatThrownBy(() -> LengthTypeCalculator.of(null, LocalDate.of(2026, 11, 30)))
                .isInstanceOf(NullPointerException.class);
    }
}
