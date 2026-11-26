package com.rocket.portal.task.entity;

import com.rocket.portal.schedule.PlannedTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** 마감 임박 알림 다시 보내기 기준 시각 (task.alert_reset_at): 마감일이 바뀌거나 완료되면 지금으로 */
class TaskAlertResetTest {

    private static final OffsetDateTime T1 = OffsetDateTime.of(2026, 11, 13, 10, 0, 0, 0, ZoneOffset.ofHours(9));
    private static final OffsetDateTime T2 = T1.plusDays(1);

    private static PlannedTask plan(LocalDate due, String reason) {
        return new PlannedTask(1L, 1L, 0, null, null, due, 0, due, due, reason, false);
    }

    private static final LocalDate NOV_17 = LocalDate.of(2026, 11, 17);

    @Test
    @DisplayName("새로 만든 할 일은 기준 시각 없음")
    void newTaskHasNoReset() {
        assertThat(Task.create(1L, plan(NOV_17, null)).getAlertResetAt()).isNull();
    }

    @Test
    @DisplayName("다시 계산: 마감일이 밀리거나 당겨지면 바뀌고, 마감일이 같으면 그대로")
    void replanResetsOnlyWhenDueDateChanges() {
        Task task = Task.create(1L, plan(NOV_17, null));

        task.replan(plan(NOV_17, "토요일"), T1);                    // 당긴 사유만 바뀜
        assertThat(task.getAlertResetAt()).isNull();

        task.replan(plan(NOV_17.plusDays(7), null), T1);           // 밀림
        assertThat(task.getAlertResetAt()).isEqualTo(T1);

        task.replan(plan(NOV_17, null), T2);                       // 다시 당겨짐
        assertThat(task.getAlertResetAt()).isEqualTo(T2);
    }

    @Test
    @DisplayName("완료하면 바뀌고, 취소 때 마감일이 같으면 완료 시각 그대로")
    void completeResets() {
        Task task = Task.create(1L, plan(NOV_17, null));

        task.complete(1L, T1);
        assertThat(task.getAlertResetAt()).isEqualTo(T1);

        task.cancelCompletion(plan(NOV_17, null), T2);
        assertThat(task.getAlertResetAt()).isEqualTo(T1);
    }

    @Test
    @DisplayName("취소 때 마감일이 다시 계산돼 바뀌면 취소 시각으로")
    void cancelWithNewDueDateResets() {
        Task task = Task.create(1L, plan(NOV_17, null));
        task.complete(1L, T1);

        task.cancelCompletion(plan(NOV_17.plusDays(1), null), T2);
        assertThat(task.getAlertResetAt()).isEqualTo(T2);
    }
}
