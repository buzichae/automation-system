package com.rocket.portal.alert.service;

import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.task.service.AlertTaskReader.AlertTask;
import com.rocket.portal.task.service.AlertTaskReader.Digest;
import com.rocket.portal.task.service.AlertTaskReader.Stage;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 하루 1회 알림 문구 (운영 측 답변 11/17). 문구를 바꾸려면 이 클래스만 고치면 된다.
 * 받는 사람의 역할마다 칸을 나눠 한 통에 적고, 빈 칸은 뺀다.
 * <pre>
 * [업무관리 포털] 11월 13일(금) 할 일 알림 · 담당자 1
 *
 * 📋 내 할 일 — 기한 지남 1건 · 마감 임박 1건 · 7일 안 마감 1건
 * 🔴 기한 지남
 * · 과정 1 / 할 일 1 (영역 1) — 마감 11월 11일(수)
 * 🟠 마감 임박
 * · 과정 1 / 할 일 2 — 마감 11월 16일(월) · 당긴 사유: 토요일
 * 🔵 7일 안 마감
 * · 과정 1 / 할 일 3 — 마감 11월 20일(금)
 *
 * 📊 리더 요약 — 기한 지남 2건 · 마감 임박 1건
 * 과정별
 * · 과정 1 — 기한 지남 1건 · 마감 임박 1건
 * 마감 가까운 순
 * · [기한 지남] 과정 1 / 할 일 1 (영역 1) — 마감 11월 11일(수)
 * 🟡 확인 필요 (완료 기록이 바뀐 일정·템플릿과 맞지 않음)
 * · 과정 1 / 할 일 5 (영역 1) — 마감 11월 10일(화)
 *
 * 📊 전체 요약 — 기한 지남 2건 · 마감 임박 1건
 * 담당자별
 * · 담당자 1 (user01@example.com) — 기한 지남 1건 · 마감 임박 0건
 * · 담당자 없음 — 기한 지남 1건 · 마감 임박 0건
 * 🟡 확인 필요 1건 (완료 기록이 바뀐 일정·템플릿과 맞지 않음) — 포털에서 확인하세요.
 * </pre>
 * <ul>
 *   <li>내 할 일: 단계마다 {@link #MAX_ITEMS_PER_STAGE}건까지 적고 나머지는 건수만</li>
 *   <li>리더 요약: 과정별 건수 + 마감 가까운 순 {@link #LEADER_ITEMS}건 (11/17 답변)</li>
 *   <li>전체 요약(관리자): 항목 없이 담당자별 건수만 (11/17 답변). 공동 담당은 사람마다 세고, 담당자가 없으면 「담당자 없음」</li>
 * </ul>
 */
public final class AlertMessageFormatter {

    static final int MAX_ITEMS_PER_STAGE = 20;
    static final int LEADER_ITEMS = 10;
    private static final String NO_ASSIGNEE = "담당자 없음";
    private static final String ATTENTION_NOTE = "(완료 기록이 바뀐 일정·템플릿과 맞지 않음)";
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("M월 d일");

    private AlertMessageFormatter() {
    }

    public static String digest(LocalDate today, String recipientName, Digest d) {
        StringBuilder sb = new StringBuilder();
        sb.append("[업무관리 포털] ").append(date(today)).append(" 할 일 알림 · ").append(recipientName).append('\n');
        mine(sb, d.mine());
        if (d.admin()) {
            if (!d.all().isEmpty() || !d.attention().isEmpty()) {
                adminSummary(sb, d.all(), d.attention());
            }
        } else if (!d.leader().isEmpty() || !d.attention().isEmpty()) {
            leaderSummary(sb, d.leader(), d.attention());
        }
        return sb.toString().stripTrailing();
    }

    // ------------------------------------------------------------------ 내 할 일

    private static void mine(StringBuilder sb, List<AlertTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        sb.append("\n📋 내 할 일 — ").append(count("기한 지남", tasks, Stage.OVERDUE))
                .append(" · ").append(count("마감 임박", tasks, Stage.DUE_SOON))
                .append(" · ").append(count("7일 안 마감", tasks, Stage.DUE_WEEK)).append('\n');
        section(sb, "🔴 기한 지남", of(tasks, Stage.OVERDUE));
        section(sb, "🟠 마감 임박", of(tasks, Stage.DUE_SOON));
        section(sb, "🔵 7일 안 마감", of(tasks, Stage.DUE_WEEK));
    }

    private static void section(StringBuilder sb, String title, List<AlertTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        sb.append(title).append('\n');
        tasks.stream().limit(MAX_ITEMS_PER_STAGE).forEach(t -> sb.append(line(t)).append('\n'));
        more(sb, tasks.size() - MAX_ITEMS_PER_STAGE);
    }

    // ------------------------------------------------------------------ 리더 요약

    private static void leaderSummary(StringBuilder sb, List<AlertTask> tasks, List<AlertTask> attention) {
        sb.append("\n📊 리더 요약 — ").append(overdueAndSoon(tasks)).append('\n');
        if (!tasks.isEmpty()) {
            sb.append("과정별\n");
            Map<Long, Counts> byCourse = new LinkedHashMap<>();
            Map<Long, String> names = new LinkedHashMap<>();
            for (AlertTask t : tasks) {
                byCourse.computeIfAbsent(t.courseId(), k -> new Counts()).add(t.stage());
                names.putIfAbsent(t.courseId(), t.courseName());
            }
            byCourse.entrySet().stream()
                    .sorted(Map.Entry.<Long, Counts>comparingByValue(Counts.ORDER)
                            .thenComparing(e -> names.get(e.getKey())))
                    .forEach(e -> sb.append("· ").append(names.get(e.getKey())).append(" — ")
                            .append(e.getValue()).append('\n'));

            sb.append("마감 가까운 순\n");
            List<AlertTask> nearest = tasks.stream()
                    .sorted(Comparator.comparing(AlertTask::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(AlertTask::taskId))
                    .toList();
            nearest.stream().limit(LEADER_ITEMS)
                    .forEach(t -> sb.append(line(t, "[" + label(t.stage()) + "] ")).append('\n'));
            more(sb, nearest.size() - LEADER_ITEMS);
        }
        section(sb, "🟡 확인 필요 " + ATTENTION_NOTE, attention);
    }

    // ------------------------------------------------------------------ 전체 요약 (관리자)

    private static void adminSummary(StringBuilder sb, List<AlertTask> tasks, List<AlertTask> attention) {
        sb.append("\n📊 전체 요약 — ").append(overdueAndSoon(tasks)).append('\n');
        if (!tasks.isEmpty()) {
            sb.append("담당자별\n");
            Map<String, Counts> byPerson = new LinkedHashMap<>();
            for (AlertTask t : tasks) {
                if (t.assignees().isEmpty()) {
                    byPerson.computeIfAbsent(NO_ASSIGNEE, k -> new Counts()).add(t.stage());
                }
                for (TaskPerson p : t.assignees()) {
                    byPerson.computeIfAbsent(person(p), k -> new Counts()).add(t.stage());
                }
            }
            byPerson.entrySet().stream()
                    .sorted(Comparator.<Map.Entry<String, Counts>, Boolean>comparing(e -> e.getKey().equals(NO_ASSIGNEE))
                            .thenComparing(Map.Entry.comparingByValue(Counts.ORDER))
                            .thenComparing(Map.Entry::getKey))
                    .forEach(e -> sb.append("· ").append(e.getKey()).append(" — ").append(e.getValue()).append('\n'));
        }
        if (!attention.isEmpty()) {
            sb.append("🟡 확인 필요 ").append(attention.size()).append("건 ").append(ATTENTION_NOTE)
                    .append(" — 포털에서 확인하세요.\n");
        }
    }

    /** 이름 (이메일). 등록 안 된 사람은 이메일만 */
    private static String person(TaskPerson p) {
        return p.name() == null ? p.email() : p.name() + " (" + p.email() + ")";
    }

    // ------------------------------------------------------------------ 공통

    private static String line(AlertTask t) {
        return line(t, "");
    }

    private static String line(AlertTask t, String prefix) {
        StringBuilder sb = new StringBuilder("· ").append(prefix).append(t.courseName()).append(" / ").append(t.taskName());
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

    private static void more(StringBuilder sb, int rest) {
        if (rest > 0) {
            sb.append("외 ").append(rest).append("건은 포털에서 확인하세요.\n");
        }
    }

    private static List<AlertTask> of(List<AlertTask> tasks, Stage stage) {
        return tasks.stream().filter(t -> t.stage() == stage).toList();
    }

    private static String count(String label, List<AlertTask> tasks, Stage stage) {
        return label + " " + of(tasks, stage).size() + "건";
    }

    private static String overdueAndSoon(List<AlertTask> tasks) {
        return count("기한 지남", tasks, Stage.OVERDUE) + " · " + count("마감 임박", tasks, Stage.DUE_SOON);
    }

    private static String label(Stage stage) {
        return switch (stage) {
            case OVERDUE -> "기한 지남";
            case DUE_SOON -> "마감 임박";
            case DUE_WEEK -> "7일 안 마감";
            case NEEDS_ATTENTION -> "확인 필요";
        };
    }

    /** 11월 13일(금) */
    static String date(LocalDate d) {
        return d.format(MONTH_DAY) + "(" + d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")";
    }

    /** 과정·담당자별 건수. 기한 지남이 많은 순, 같으면 임박이 많은 순 */
    private static final class Counts {
        static final Comparator<Counts> ORDER = Comparator.<Counts>comparingInt(c -> -c.overdue)
                .thenComparingInt(c -> -c.dueSoon);

        int overdue;
        int dueSoon;

        void add(Stage stage) {
            if (stage == Stage.OVERDUE) {
                overdue++;
            } else if (stage == Stage.DUE_SOON) {
                dueSoon++;
            }
        }

        @Override
        public String toString() {
            return "기한 지남 " + overdue + "건 · 마감 임박 " + dueSoon + "건";
        }
    }
}
