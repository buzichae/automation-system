package com.rocket.portal.alert.service;

import com.rocket.portal.task.service.AlertTaskReader.AlertTask;
import com.rocket.portal.task.service.AlertTaskReader.Stage;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * 하루 1회 알림 문구. 문구를 바꾸려면 이 클래스만 고치면 된다.
 * <pre>
 * [업무관리 포털] 11월 13일(금) 할 일 알림 · 담당자 1
 * 기한 지남 1건 · 마감 임박 2건
 *
 * 🔴 기한 지남
 * · 과정 1 / 할 일 T1 (영역 1) — 마감 11월 11일(수)
 * 🟠 마감 임박
 * · 과정 1 / 할 일 T2 — 마감 11월 16일(월) · 당긴 사유: 토요일
 * · …
 * 외 3건은 포털에서 확인하세요.
 *
 * 🟡 확인 필요 (완료 기록이 바뀐 일정·템플릿과 맞지 않음)
 * · 과정 1 / 할 일 T5 (영역 1) — 마감 11월 10일(화)
 * </pre>
 * 확인 필요 건수는 있을 때만 둘째 줄에 붙인다 (리더·관리자만 받음, 운영 측 답변 11/16).
 * 단계마다 {@link #MAX_ITEMS_PER_STAGE}건까지만 적고 나머지는 건수만 알린다 (관리자는 전체라 길어질 수 있음).
 */
public final class AlertMessageFormatter {

    static final int MAX_ITEMS_PER_STAGE = 20;
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("M월 d일");

    private AlertMessageFormatter() {
    }

    public static String digest(LocalDate today, String recipientName, List<AlertTask> tasks) {
        List<AlertTask> overdue = tasks.stream().filter(t -> t.stage() == Stage.OVERDUE).toList();
        List<AlertTask> dueSoon = tasks.stream().filter(t -> t.stage() == Stage.DUE_SOON).toList();
        List<AlertTask> attention = tasks.stream().filter(t -> t.stage() == Stage.NEEDS_ATTENTION).toList();

        StringBuilder sb = new StringBuilder();
        sb.append("[업무관리 포털] ").append(date(today)).append(" 할 일 알림 · ").append(recipientName).append('\n');
        sb.append("기한 지남 ").append(overdue.size()).append("건 · 마감 임박 ").append(dueSoon.size()).append('건');
        if (!attention.isEmpty()) {
            sb.append(" · 확인 필요 ").append(attention.size()).append('건');
        }
        sb.append('\n');
        section(sb, "🔴 기한 지남", overdue);
        section(sb, "🟠 마감 임박", dueSoon);
        section(sb, "🟡 확인 필요 (완료 기록이 바뀐 일정·템플릿과 맞지 않음)", attention);
        return sb.toString().stripTrailing();
    }

    private static void section(StringBuilder sb, String title, List<AlertTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        sb.append('\n').append(title).append('\n');
        tasks.stream().limit(MAX_ITEMS_PER_STAGE).forEach(t -> sb.append(line(t)).append('\n'));
        if (tasks.size() > MAX_ITEMS_PER_STAGE) {
            sb.append("외 ").append(tasks.size() - MAX_ITEMS_PER_STAGE).append("건은 포털에서 확인하세요.\n");
        }
    }

    private static String line(AlertTask t) {
        StringBuilder sb = new StringBuilder("· ").append(t.courseName()).append(" / ").append(t.taskName());
        if (t.areaName() != null) {
            sb.append(" (").append(t.areaName()).append(')');
        }
        if (t.dueDate() != null) {
            sb.append(" — 마감 ").append(date(t.dueDate()));
        }
        if (t.shiftReason() != null) {
            sb.append(" · 당긴 사유: ").append(t.shiftReason());
        }
        return sb.toString();
    }

    /** 11월 13일(금) */
    static String date(LocalDate d) {
        return d.format(MONTH_DAY) + "(" + d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")";
    }
}
