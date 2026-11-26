package com.rocket.portal.alert.service;

import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.task.service.AlertTaskReader.AlertTask;
import com.rocket.portal.task.service.AlertTaskReader.Digest;
import com.rocket.portal.task.service.AlertTaskReader.Stage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 하루 1회 알림 문구 (운영 측 답변 11/17: 담당자 목록 · 리더 과정별 요약 · 관리자 담당자별 건수) */
class AlertMessageFormatterTest {

    private static final LocalDate FRI = LocalDate.of(2026, 11, 13);
    private static final TaskPerson USER1 = new TaskPerson("user01@example.com", "담당자 1");
    private static final TaskPerson USER2 = new TaskPerson("user02@example.com", "담당자 2");

    private static AlertTask task(long id, Stage stage, long courseId, String area, LocalDate due, String reason,
                                  TaskPerson... assignees) {
        return new AlertTask(id, stage, courseId, "과정 " + courseId, "할 일 " + id, area, due, reason, List.of(assignees));
    }

    private static LocalDate nov(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private static Digest mine(List<AlertTask> tasks) {
        return new Digest(false, tasks, List.of(), List.of(), List.of());
    }

    @Test
    @DisplayName("담당자: 기한 지남·임박·7일 안을 단계별로, 영역·당긴 사유는 있을 때만")
    void formatsMyTasks() {
        String text = AlertMessageFormatter.digest(FRI, "담당자 1", mine(List.of(
                task(1, Stage.OVERDUE, 1, "영역 1", nov(11), null),
                task(2, Stage.DUE_SOON, 1, null, nov(16), "토요일"),
                task(3, Stage.DUE_WEEK, 1, null, nov(20), null))));

        assertThat(text).isEqualTo("""
                [업무관리 포털] 11월 13일(금) 할 일 알림 · 담당자 1

                📋 내 할 일 — 기한 지남 1건 · 마감 임박 1건 · 7일 안 마감 1건
                🔴 기한 지남
                · 과정 1 / 할 일 1 (영역 1) — 마감 11월 11일(수)
                🟠 마감 임박
                · 과정 1 / 할 일 2 — 마감 11월 16일(월) · 당긴 사유: 토요일
                🔵 7일 안 마감
                · 과정 1 / 할 일 3 — 마감 11월 20일(금)""");
    }

    @Test
    @DisplayName("담당자: 빈 단계는 제목을 빼고, 단계마다 20건 넘으면 나머지는 건수만")
    void truncatesLongSections() {
        List<AlertTask> tasks = new ArrayList<>();
        for (int i = 1; i <= 23; i++) {
            tasks.add(task(i, Stage.OVERDUE, 1, null, nov(12), null));
        }
        String text = AlertMessageFormatter.digest(FRI, "담당자 1", mine(tasks));

        assertThat(text).contains("기한 지남 23건 · 마감 임박 0건 · 7일 안 마감 0건")
                .doesNotContain("🟠", "🔵")
                .contains("할 일 20 —").doesNotContain("할 일 21 —")
                .endsWith("외 3건은 포털에서 확인하세요.");
        assertThat(text.lines().filter(l -> l.startsWith("· "))).hasSize(20);
    }

    @Test
    @DisplayName("리더: 과정별 건수(기한 지남 많은 순) + 마감 가까운 순 항목, 확인 필요는 항목으로")
    void formatsLeaderSummary() {
        Digest d = new Digest(false, List.of(), List.of(
                task(1, Stage.OVERDUE, 1, "영역 1", nov(11), null),
                task(4, Stage.OVERDUE, 2, null, nov(10), null),
                task(6, Stage.OVERDUE, 2, null, nov(12), null),
                task(2, Stage.DUE_SOON, 1, null, nov(16), "토요일")),
                List.of(), List.of(task(5, Stage.NEEDS_ATTENTION, 1, "영역 1", nov(10), null)));

        assertThat(AlertMessageFormatter.digest(FRI, "리더 1", d)).isEqualTo("""
                [업무관리 포털] 11월 13일(금) 할 일 알림 · 리더 1

                📊 리더 요약 — 기한 지남 3건 · 마감 임박 1건
                과정별
                · 과정 2 — 기한 지남 2건 · 마감 임박 0건
                · 과정 1 — 기한 지남 1건 · 마감 임박 1건
                마감 가까운 순
                · [기한 지남] 과정 2 / 할 일 4 — 마감 11월 10일(화)
                · [기한 지남] 과정 1 / 할 일 1 (영역 1) — 마감 11월 11일(수)
                · [기한 지남] 과정 2 / 할 일 6 — 마감 11월 12일(목)
                · [마감 임박] 과정 1 / 할 일 2 — 마감 11월 16일(월) · 당긴 사유: 토요일
                🟡 확인 필요 (완료 기록이 바뀐 일정·템플릿과 맞지 않음)
                · 과정 1 / 할 일 5 (영역 1) — 마감 11월 10일(화)""");
    }

    @Test
    @DisplayName("리더: 항목은 마감 가까운 순 10건까지, 나머지는 건수만")
    void limitsLeaderItems() {
        List<AlertTask> tasks = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            tasks.add(task(i, Stage.OVERDUE, 1, null, nov(i), null));
        }
        String text = AlertMessageFormatter.digest(FRI, "리더 1", new Digest(false, List.of(), tasks, List.of(), List.of()));

        assertThat(text).contains("· 과정 1 — 기한 지남 12건 · 마감 임박 0건")
                .contains("할 일 10 —").doesNotContain("할 일 11 —")
                .endsWith("외 2건은 포털에서 확인하세요.");
        assertThat(text.lines().filter(l -> l.startsWith("· ["))).hasSize(10);
    }

    @Test
    @DisplayName("관리자: 항목 없이 담당자별 건수만. 공동 담당은 사람마다, 담당자 없음은 맨 뒤, 확인 필요는 건수만")
    void formatsAdminSummary() {
        Digest d = new Digest(true, List.of(), List.of(), List.of(
                task(1, Stage.OVERDUE, 1, "영역 1", nov(11), null, USER1),
                task(2, Stage.DUE_SOON, 1, "영역 2", nov(16), null, USER1, USER2),
                task(6, Stage.OVERDUE, 2, "영역 1", nov(12), null),
                task(7, Stage.OVERDUE, 2, "영역 2", nov(12), null, new TaskPerson("x@example.com", null))),
                List.of(task(5, Stage.NEEDS_ATTENTION, 1, "영역 1", nov(10), null)));

        assertThat(AlertMessageFormatter.digest(FRI, "관리자 1", d)).isEqualTo("""
                [업무관리 포털] 11월 13일(금) 할 일 알림 · 관리자 1

                📊 전체 요약 — 기한 지남 3건 · 마감 임박 1건
                담당자별
                · 담당자 1 (user01@example.com) — 기한 지남 1건 · 마감 임박 1건
                · x@example.com — 기한 지남 1건 · 마감 임박 0건
                · 담당자 2 (user02@example.com) — 기한 지남 0건 · 마감 임박 1건
                · 담당자 없음 — 기한 지남 1건 · 마감 임박 0건
                🟡 확인 필요 1건 (완료 기록이 바뀐 일정·템플릿과 맞지 않음) — 포털에서 확인하세요.""");
    }

    @Test
    @DisplayName("역할이 여러 개면 한 통에 칸을 나눠 적는다 (내 할 일 → 리더 요약)")
    void combinesSections() {
        Digest d = new Digest(false,
                List.of(task(1, Stage.OVERDUE, 1, "영역 1", nov(11), null)),
                List.of(task(1, Stage.OVERDUE, 1, "영역 1", nov(11), null)),
                List.of(), List.of());

        String text = AlertMessageFormatter.digest(FRI, "리더 1", d);
        assertThat(text.indexOf("📋 내 할 일")).isPositive().isLessThan(text.indexOf("📊 리더 요약"));
        assertThat(d.rows()).hasSize(1);   // 같은 할 일·단계는 한 줄로 기록
    }
}
