package com.rocket.portal.task.service;

import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.ScopeSql;
import com.rocket.portal.security.TaskScopePolicy;
import com.rocket.portal.user.entity.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 메신저 알림 대상 할 일 (PROJECT_OVERVIEW 4.10). 화면 목록과 같은 SQL·범위·상태 계산을 쓴다.
 * <pre>
 * 관리자   전체
 * 리더     리더 범위 (GET /api/tasks?scope=leader 와 같음, 16번)
 * 담당자   내가 담당인 할 일 (GET /api/tasks/my 기본 범위와 같음, 폐쇄된 조직 제외 17번)
 * </pre>
 * 역할이 여러 개면 합친다. 상태는 기한 지남(OVERDUE)과 임박(DUE_SOON)만, 상시 업무는 빼고(24·30번), 완료는 안 나온다.
 * <p>
 * 확인 필요(NEEDS_ATTENTION): 완료 기록이 바뀐 템플릿·일정과 맞지 않는 할 일 (needs_attention, 23·26번).
 * 운영 측 답변 11/16 「확인 필요 항목은 모두 메신저로」. 받는 사람은 해결 표시를 할 수 있는 사람과 같게(23번 답: 16번 확인 범위)
 * 관리자 전체 · 리더는 확인(REVIEW) 범위만 (영역 리더가 보기만 하는 같은 조직 다른 영역은 뺌) · 담당자는 받지 않음
 */
@Component
@RequiredArgsConstructor
public class AlertTaskReader {

    private static final String SELECT_SQL = """
             SELECT id, course_name, name, area_name, due_date, shift_reason, display_status FROM v
              WHERE display_status IN ('OVERDUE', 'DUE_SOON') AND NOT always""";

    private static final String ATTENTION_SQL = """
             SELECT id, course_name, name, area_name, due_date, shift_reason, org_unit_id, public_org, area_id FROM v
              WHERE done AND needs_attention AND NOT always""";

    private final JdbcClient jdbc;

    /** 알림 단계 (alert.stage 값과 같음). 메시지에 이 순서로 적는다 */
    public enum Stage {
        OVERDUE, DUE_SOON, NEEDS_ATTENTION
    }

    /** 알림 한 줄 */
    public record AlertTask(long taskId, Stage stage, String courseName, String taskName,
                            String areaName, LocalDate dueDate, String shiftReason) {
    }

    /** 기한 지남 → 임박 → 확인 필요, 그 안에서는 마감일·ID 순 (마감일 없으면 뒤로) */
    @Transactional(readOnly = true)
    public List<AlertTask> read(CurrentUser user, TaskStatusCalculator calculator) {
        Map<Long, AlertTask> byId = new LinkedHashMap<>();
        if (user.isAdmin()) {
            query("", user, calculator).forEach(t -> byId.putIfAbsent(t.taskId(), t));
        } else {
            if (user.isLeader()) {
                query(TaskSearchService.LEADER_SCOPE_SQL, user, calculator).forEach(t -> byId.putIfAbsent(t.taskId(), t));
            }
            if (user.hasRole(Role.ASSIGNEE)) {
                query(TaskSearchService.myWhere(false), user, calculator).forEach(t -> byId.putIfAbsent(t.taskId(), t));
            }
        }
        if (user.isAdmin() || user.isLeader()) {
            attention(user, calculator).forEach(t -> byId.putIfAbsent(t.taskId(), t));
        }
        return byId.values().stream()
                .sorted(Comparator.comparing(AlertTask::stage)
                        .thenComparing(AlertTask::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AlertTask::taskId))
                .toList();
    }

    /** 확인 필요 할 일 중 이 사람이 해결 표시를 할 수 있는 것 (관리자 전체, 리더는 확인 범위) */
    private List<AlertTask> attention(CurrentUser user, TaskStatusCalculator calculator) {
        String where = user.isAdmin() ? "" : TaskSearchService.LEADER_SCOPE_SQL;
        return jdbc.sql("WITH v AS (" + TaskSearchService.BASE_SQL + where + ") " + ATTENTION_SQL)
                .params(params(user, calculator))
                .query((rs, n) -> {
                    TaskScopePolicy.TaskLocation location = new TaskScopePolicy.TaskLocation(
                            rs.getObject("org_unit_id", Long.class), rs.getBoolean("public_org"),
                            rs.getObject("area_id", Long.class), false);
                    if (!TaskScopePolicy.access(user, location).canReview()) {
                        return null;
                    }
                    return new AlertTask(rs.getLong("id"), Stage.NEEDS_ATTENTION,
                            rs.getString("course_name"), rs.getString("name"), rs.getString("area_name"),
                            rs.getObject("due_date", LocalDate.class), rs.getString("shift_reason"));
                })
                .list().stream().filter(java.util.Objects::nonNull).toList();
    }

    private static Map<String, Object> params(CurrentUser user, TaskStatusCalculator calculator) {
        Map<String, Object> params = new HashMap<>();
        ScopeSql.putViewerParams(params, user);
        params.put("seesClosedOrg", TaskSearchService.seesClosedOrg(user));
        TaskSearchService.putStatusParams(params, calculator);
        return params;
    }

    private List<AlertTask> query(String where, CurrentUser user, TaskStatusCalculator calculator) {
        return jdbc.sql("WITH v AS (" + TaskSearchService.BASE_SQL + where + ") " + SELECT_SQL)
                .params(params(user, calculator))
                .query((rs, n) -> new AlertTask(rs.getLong("id"),
                        Stage.valueOf(rs.getString("display_status")),
                        rs.getString("course_name"), rs.getString("name"), rs.getString("area_name"),
                        rs.getObject("due_date", LocalDate.class), rs.getString("shift_reason")))
                .list();
    }
}
