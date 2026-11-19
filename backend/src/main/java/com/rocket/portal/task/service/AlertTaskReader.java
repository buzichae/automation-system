package com.rocket.portal.task.service;

import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.ScopeSql;
import com.rocket.portal.security.TaskScopePolicy;
import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.user.entity.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * 메신저 알림 대상 할 일 (PROJECT_OVERVIEW 4.10, 운영 측 답변 11/16·11/17). 화면 목록과 같은 SQL·상태 계산을 쓴다.
 * 받는 사람의 역할마다 칸을 나눠 읽는다 (한 사람에게 하루 한 통, 칸은 {@link Digest}).
 * <pre>
 * 내 할 일   담당자 역할: 내가 담당인 할 일 (GET /api/tasks/my 기본 범위, 폐쇄된 조직 제외 17번)
 *            기한 지남·임박·7일 안 마감 (11/17 답변: 7일 안은 따로 알리지 않고 이 목록에만)
 * 리더 요약  리더 역할(관리자 아님): 리더 범위 중 <b>확인할 수 있는 할 일만</b>, 기한 지남·임박
 *            11/17 답변 「리더는 자기 조직 단위, 영역 리더는 지정 영역만」 → 영역 리더가 화면에서 보기만 하는
 *            같은 조직 다른 영역은 알림에서 뺀다 (화면·API 는 그대로, 판정은 TaskScopePolicy 의 확인 권한)
 * 전체 요약  관리자: 전체 할 일의 기한 지남·임박 + 할 일마다 활성 담당자 (담당자별 건수로 보냄)
 * 확인 필요  관리자 전체 · 리더는 확인 범위 (11/16 답변, 23번 답: 16번 확인 범위). 담당자는 받지 않음
 * </pre>
 * 상시 업무·완료는 기한 지남·임박·7일 안에 안 나온다 (24·30번).
 */
@Component
@RequiredArgsConstructor
public class AlertTaskReader {

    private static final String SELECT_SQL = """
             SELECT id, course_id, course_name, name, area_name, area_id, owner_id, due_date, shift_reason,
                    org_unit_id, public_org, display_status FROM v
              WHERE display_status IN (:stages) AND NOT always""";

    private static final String ATTENTION_SQL = """
             SELECT id, course_id, course_name, name, area_name, area_id, owner_id, due_date, shift_reason,
                    org_unit_id, public_org, 'NEEDS_ATTENTION' AS display_status FROM v
              WHERE done AND needs_attention AND NOT always""";

    private static final List<String> MY_STAGES = List.of("OVERDUE", "DUE_SOON", "DUE_WEEK");
    private static final List<String> SUMMARY_STAGES = List.of("OVERDUE", "DUE_SOON");

    private final JdbcClient jdbc;
    private final TaskAssigneeReader assigneeReader;

    /** 알림 단계 (alert.stage 값과 같음). 메시지에 이 순서로 적는다 */
    public enum Stage {
        OVERDUE, DUE_SOON, DUE_WEEK, NEEDS_ATTENTION
    }

    /**
     * 알림 한 줄.
     *
     * @param assignees 이 할 일의 담당자 (관리자 전체 요약에서만 채움, 그 밖은 빈 목록). 비어 있으면 담당자 없음
     */
    public record AlertTask(long taskId, Stage stage, long courseId, String courseName, String taskName,
                            String areaName, LocalDate dueDate, String shiftReason, List<TaskPerson> assignees) {
    }

    /**
     * 한 사람에게 보낼 알림. 칸마다 기한 지남 → 임박 → 7일 안, 그 안에서는 마감일·ID 순.
     *
     * @param admin     관리자인지 (관리자는 리더 요약 대신 전체 요약)
     * @param mine      내 할 일 (담당자 역할)
     * @param leader    리더 요약 (리더 역할, 관리자면 비어 있음)
     * @param all       전체 요약 (관리자)
     * @param attention 확인 필요 (관리자·리더)
     */
    public record Digest(boolean admin, List<AlertTask> mine, List<AlertTask> leader, List<AlertTask> all, List<AlertTask> attention) {

        public boolean isEmpty() {
            return mine.isEmpty() && leader.isEmpty() && all.isEmpty() && attention.isEmpty();
        }

        /** 조건에 맞는 줄만 남긴다 (이미 보낸 알림 빼기) */
        public Digest filter(Predicate<AlertTask> keep) {
            return new Digest(admin, only(mine, keep), only(leader, keep), only(all, keep), only(attention, keep));
        }

        /** alert 표에 남길 줄: 칸이 달라도 같은 할 일·단계는 한 줄 */
        public List<AlertTask> rows() {
            Map<String, AlertTask> rows = new LinkedHashMap<>();
            Stream.of(mine, leader, all, attention).flatMap(List::stream)
                    .forEach(t -> rows.putIfAbsent(t.taskId() + ":" + t.stage(), t));
            return List.copyOf(rows.values());
        }

        private static List<AlertTask> only(List<AlertTask> tasks, Predicate<AlertTask> keep) {
            return tasks.stream().filter(keep).toList();
        }
    }

    @Transactional(readOnly = true)
    public Digest read(CurrentUser user, TaskStatusCalculator calculator) {
        List<AlertTask> mine = user.hasRole(Role.ASSIGNEE)
                ? query(TaskSearchService.myWhere(false), MY_STAGES, user, calculator).map(Row::task).toList()
                : List.of();
        List<AlertTask> leader = user.isLeader() && !user.isAdmin()
                ? query(TaskSearchService.LEADER_SCOPE_SQL, SUMMARY_STAGES, user, calculator)
                        .filter(r -> canReviewForAlert(user, r)).map(Row::task).toList()
                : List.of();
        List<AlertTask> all = user.isAdmin() ? withAssignees(query("", SUMMARY_STAGES, user, calculator).toList()) : List.of();
        List<AlertTask> attention = user.isAdmin() || user.isLeader() ? attention(user, calculator) : List.of();
        return new Digest(user.isAdmin(), sorted(mine), sorted(leader), sorted(all), sorted(attention));
    }

    /**
     * 리더 알림 범위: 확인할 수 있는 할 일만 (화면의 확인 권한과 같은 판정, 16번 표).
     * 보통 조직은 11/17 답변 「자기 조직 단위·지정 영역만」 그대로이고, 영역 리더가 보기만 하는 같은 조직 다른 영역은 빠진다.
     * 폐쇄된(전체 공개) 조직 과정은 화면과 같게 <b>모든 리더</b>가 받는다 (팀 결정):
     * 10번 「조직이 폐쇄되면 다른 조직 리더가 관리」, 담당자는 볼 수 없어(17번) 리더가 알지 못하면 마감을 놓친다.
     * TODO(추후 논의): 폐쇄된 조직 과정의 리더 알림 범위 — 실제 운영해 보고 리더 전원에게 가는 것이 많으면
     * 이 판정에서 publicOrg 를 false 로 넘겨 그 조직 단위·그 영역 리더만으로 되돌린다
     */
    private static boolean canReviewForAlert(CurrentUser user, Row r) {
        return TaskScopePolicy.access(user,
                new TaskScopePolicy.TaskLocation(r.orgUnitId(), r.publicOrg(), r.areaId(), false))
                .canReview();
    }

    /** 확인 필요 할 일 중 이 사람이 해결 표시를 할 수 있는 것 (관리자 전체, 리더는 확인 범위, 11/16 답변 그대로) */
    private List<AlertTask> attention(CurrentUser user, TaskStatusCalculator calculator) {
        String where = user.isAdmin() ? "" : TaskSearchService.LEADER_SCOPE_SQL;
        return jdbc.sql("WITH v AS (" + TaskSearchService.BASE_SQL + where + ") " + ATTENTION_SQL)
                .params(params(user, calculator))
                .query(AlertTaskReader::row)
                .list().stream()
                .filter(r -> TaskScopePolicy.access(user, new TaskScopePolicy.TaskLocation(
                        r.orgUnitId(), r.publicOrg(), r.areaId(), false)).canReview())
                .map(Row::task)
                .toList();
    }

    /** 관리자 전체 요약: 할 일마다 담당자 (맡은 사람이 있으면 그 사람만, 화면 assignees 와 같은 기준) */
    private List<AlertTask> withAssignees(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        TaskAssigneeReader.Assignees assignees = assigneeReader.load(rows.stream().map(r -> r.task().courseId()).distinct().toList());
        Function<Long, TaskPerson> owners = assigneeReader.people(rows.stream().map(Row::ownerId).filter(Objects::nonNull).toList());
        // 비활성(퇴사 등)·승인 대기 사용자는 실제로 일을 하지 않으므로 건수에서 뺀다 → 남는 사람이 없으면 「담당자 없음」.
        // 등록 안 된 이메일(가입 전 배정)은 그대로 센다 (화면의 「등록 안 된 사람」과 같음)
        Set<String> notActive = new HashSet<>(jdbc.sql("SELECT email FROM app_user WHERE status <> 'ACTIVE'")
                .query(String.class).list());
        List<AlertTask> tasks = new ArrayList<>(rows.size());
        for (Row r : rows) {
            AlertTask t = r.task();
            List<TaskPerson> people = (r.ownerId() != null && owners.apply(r.ownerId()) != null
                    ? List.of(owners.apply(r.ownerId()))
                    : assignees.of(t.courseId(), r.areaId()))
                    .stream().filter(p -> !notActive.contains(p.email())).toList();
            tasks.add(new AlertTask(t.taskId(), t.stage(), t.courseId(), t.courseName(), t.taskName(), t.areaName(),
                    t.dueDate(), t.shiftReason(), people));
        }
        return tasks;
    }

    private static List<AlertTask> sorted(List<AlertTask> tasks) {
        return tasks.stream()
                .sorted(Comparator.comparing(AlertTask::stage)
                        .thenComparing(AlertTask::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AlertTask::taskId))
                .toList();
    }

    private static Map<String, Object> params(CurrentUser user, TaskStatusCalculator calculator) {
        Map<String, Object> params = new HashMap<>();
        ScopeSql.putViewerParams(params, user);
        params.put("seesClosedOrg", TaskSearchService.seesClosedOrg(user));
        TaskSearchService.putStatusParams(params, calculator);
        return params;
    }

    private Stream<Row> query(String where, List<String> stages, CurrentUser user, TaskStatusCalculator calculator) {
        return jdbc.sql("WITH v AS (" + TaskSearchService.BASE_SQL + where + ") " + SELECT_SQL)
                .params(params(user, calculator))
                .param("stages", stages)
                .query(AlertTaskReader::row)
                .list().stream();
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(new AlertTask(rs.getLong("id"), Stage.valueOf(rs.getString("display_status")),
                rs.getLong("course_id"), rs.getString("course_name"), rs.getString("name"), rs.getString("area_name"),
                rs.getObject("due_date", LocalDate.class), rs.getString("shift_reason"), List.of()),
                rs.getObject("area_id", Long.class), rs.getObject("owner_id", Long.class),
                rs.getObject("org_unit_id", Long.class), rs.getBoolean("public_org"));
    }

    /** 범위 판정에만 쓰는 값까지 담은 한 줄 */
    private record Row(AlertTask task, Long areaId, Long ownerId, Long orgUnitId, boolean publicOrg) {
    }
}
