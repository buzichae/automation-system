package com.rocket.portal.task;

import com.rocket.portal.schedule.BusinessDayCalculator;
import com.rocket.portal.task.entity.TaskDisplayStatus;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.task.service.TaskStatusCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 할 일 상태 계산. 오늘 2026-11-09(월), 임박 기준 3영업일, 공휴일 2026-11-20(금) 하나.
 */
class TaskStatusCalculatorTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 9);
    private static final BusinessDayCalculator DAYS = new BusinessDayCalculator(Map.of(LocalDate.of(2026, 11, 20), "공휴일 1"));

    private static TaskDisplayStatus todo(LocalDate today, String due) {
        return new TaskStatusCalculator(DAYS, today, 3).status(TaskStatus.TODO, false, LocalDate.parse(due), false, false);
    }

    @ParameterizedTest(name = "마감 {0} → {1}")
    @CsvSource({
            "2026-11-06, OVERDUE",     // 지난 금요일
            "2026-11-09, DUE_SOON",    // 오늘 마감 (0영업일)
            "2026-11-12, DUE_SOON",    // 화·수·목 = 3영업일
            "2026-11-13, DUE_WEEK",    // 4영업일, 7일 안
            "2026-11-16, DUE_WEEK",    // 딱 7일 뒤
            "2026-11-17, PLANNED"
    })
    @DisplayName("미완료: 기한 지남 · 임박(영업일) · 7일 안 · 예정")
    void todoByDueDate(String due, TaskDisplayStatus expected) {
        assertThat(todo(MONDAY, due)).isEqualTo(expected);
    }

    @Test
    @DisplayName("임박은 영업일로 센다: 주말·공휴일은 세지 않는다")
    void dueSoonSkipsNonBusinessDays() {
        LocalDate thursday = LocalDate.of(2026, 11, 12);
        assertThat(todo(thursday, "2026-11-17")).isEqualTo(TaskDisplayStatus.DUE_SOON);   // 금·월·화 = 3 (주말 건너뜀)
        assertThat(todo(thursday, "2026-11-18")).isEqualTo(TaskDisplayStatus.DUE_WEEK);

        LocalDate tuesday = LocalDate.of(2026, 11, 17);
        assertThat(todo(tuesday, "2026-11-23")).isEqualTo(TaskDisplayStatus.DUE_SOON);    // 수·목·(금 공휴일)·월 = 3
    }

    @Test
    @DisplayName("임박 기준이 0이면 오늘 마감만 임박")
    void zeroDueSoon() {
        TaskStatusCalculator c = new TaskStatusCalculator(DAYS, MONDAY, 0);
        assertThat(c.status(TaskStatus.TODO, false, MONDAY, false, false)).isEqualTo(TaskDisplayStatus.DUE_SOON);
        assertThat(c.status(TaskStatus.TODO, false, MONDAY.plusDays(1), false, false)).isEqualTo(TaskDisplayStatus.DUE_WEEK);
    }

    @Test
    @DisplayName("완료: 확인이 필요한데 확인 전이면 확인 대기, 아니면 완료 (마감일과 상관없음)")
    void done() {
        TaskStatusCalculator c = new TaskStatusCalculator(DAYS, MONDAY, 3);
        LocalDate past = LocalDate.of(2026, 11, 2);
        assertThat(c.status(TaskStatus.DONE, false, past, true, false)).isEqualTo(TaskDisplayStatus.AWAITING_REVIEW);
        assertThat(c.status(TaskStatus.DONE, false, past, true, true)).isEqualTo(TaskDisplayStatus.DONE);
        assertThat(c.status(TaskStatus.DONE, false, past, false, false)).isEqualTo(TaskDisplayStatus.DONE);
    }

    @Test
    @DisplayName("상시 업무는 언제나 ALWAYS")
    void always() {
        TaskStatusCalculator c = new TaskStatusCalculator(DAYS, MONDAY, 3);
        assertThat(c.status(TaskStatus.TODO, true, null, false, false)).isEqualTo(TaskDisplayStatus.ALWAYS);
    }
}
