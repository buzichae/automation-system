package com.rocket.portal.alert.service;

import com.rocket.portal.task.entity.TaskDisplayStatus;
import com.rocket.portal.task.service.AlertTaskReader.AlertTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AlertMessageFormatterTest {

    private static final LocalDate FRI = LocalDate.of(2026, 11, 13);

    private static AlertTask task(long id, TaskDisplayStatus stage, String area, LocalDate due, String reason) {
        return new AlertTask(id, stage, "과정 1", "할 일 " + id, area, due, reason);
    }

    @Test
    @DisplayName("단계별로 나눠 적고, 영역·당긴 사유는 있을 때만")
    void formatsSections() {
        String text = AlertMessageFormatter.digest(FRI, "담당자 1", List.of(
                task(1, TaskDisplayStatus.OVERDUE, "영역 1", LocalDate.of(2026, 11, 11), null),
                task(2, TaskDisplayStatus.DUE_SOON, null, LocalDate.of(2026, 11, 16), "토요일")));

        assertThat(text).isEqualTo("""
                [업무관리 포털] 11월 13일(금) 할 일 알림 · 담당자 1
                기한 지남 1건 · 마감 임박 1건

                🔴 기한 지남
                · 과정 1 / 할 일 1 (영역 1) — 마감 11월 11일(수)

                🟠 마감 임박
                · 과정 1 / 할 일 2 — 마감 11월 16일(월) · 당긴 사유: 토요일""");
    }

    @Test
    @DisplayName("빈 단계는 제목을 빼고, 단계마다 20건 넘으면 나머지는 건수만")
    void truncatesLongSections() {
        List<AlertTask> tasks = new ArrayList<>();
        for (int i = 1; i <= 23; i++) {
            tasks.add(task(i, TaskDisplayStatus.OVERDUE, null, LocalDate.of(2026, 11, 12), null));
        }
        String text = AlertMessageFormatter.digest(FRI, "관리자 1", tasks);

        assertThat(text).contains("기한 지남 23건 · 마감 임박 0건")
                .doesNotContain("🟠")
                .contains("할 일 20 —").doesNotContain("할 일 21 —")
                .endsWith("외 3건은 포털에서 확인하세요.");
        assertThat(text.lines().filter(l -> l.startsWith("· "))).hasSize(20);
    }
}
