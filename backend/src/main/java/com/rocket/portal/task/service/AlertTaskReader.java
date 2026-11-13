package com.rocket.portal.task.service;

import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.ScopeSql;
import com.rocket.portal.task.entity.TaskDisplayStatus;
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
 */
@Component
@RequiredArgsConstructor
public class AlertTaskReader {

    private static final String SELECT_SQL = """
             SELECT id, course_name, name, area_name, due_date, shift_reason, display_status FROM v
              WHERE display_status IN ('OVERDUE', 'DUE_SOON') AND NOT always""";

    private final JdbcClient jdbc;

    /** 알림 한 줄. stage 는 OVERDUE · DUE_SOON */
    public record AlertTask(long taskId, TaskDisplayStatus stage, String courseName, String taskName,
                            String areaName, LocalDate dueDate, String shiftReason) {
    }

    /** 기한 지남 먼저, 그다음 마감일·ID 순 */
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
        return byId.values().stream()
                .sorted(Comparator.comparing((AlertTask t) -> t.stage() == TaskDisplayStatus.OVERDUE ? 0 : 1)
                        .thenComparing(AlertTask::dueDate)
                        .thenComparing(AlertTask::taskId))
                .toList();
    }

    private List<AlertTask> query(String where, CurrentUser user, TaskStatusCalculator calculator) {
        Map<String, Object> params = new HashMap<>();
        ScopeSql.putViewerParams(params, user);
        params.put("seesClosedOrg", TaskSearchService.seesClosedOrg(user));
        TaskSearchService.putStatusParams(params, calculator);
        return jdbc.sql("WITH v AS (" + TaskSearchService.BASE_SQL + where + ") " + SELECT_SQL)
                .params(params)
                .query((rs, n) -> new AlertTask(rs.getLong("id"),
                        TaskDisplayStatus.valueOf(rs.getString("display_status")),
                        rs.getString("course_name"), rs.getString("name"), rs.getString("area_name"),
                        rs.getObject("due_date", LocalDate.class), rs.getString("shift_reason")))
                .list();
    }
}
