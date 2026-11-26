package com.rocket.portal.security;

import com.rocket.portal.user.entity.Role;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 목록 쿼리에 붙이는 범위 조건. {@link TaskScopePolicy} 의 표(질의응답 10·15·16·17번, 운영 측 추가 답변)를 SQL 로 옮긴 것이라
 * 두 곳이 같아야 한다. SQL 은 상수로만 두고 사용자 값은 {@link #putViewerParams} 의 파라미터로만 넘긴다.
 * <p>
 * 별칭: 할 일 t, 과정 c, 조직 단위 o (LEFT JOIN org_unit o ON o.id = c.org_unit_id)
 */
public final class ScopeSql {

    /** 없는 ID. IN 목록이 비면 SQL 이 깨지므로 늘 하나 넣어 둔다 */
    private static final long NO_ID = -1L;

    /** 리더 역할로 볼 수 있는 과정 조건 (괄호 안, 할 일 조건과 무관한 부분) */
    private static final String LEADER_COURSE = """
            (COALESCE(o.is_public, false)
             OR c.org_unit_id IN (:leaderOrgUnitIds)
             OR (:isAreaLeader AND c.org_unit_id = :leaderOwnOrgUnitId))""";

    /**
     * 리더·관리자 역할로 볼 수 있는(VIEW 이상) 할 일 (GET /api/tasks?scope=leader, 리더 홈).
     * 관리자 전체 / 폐쇄된 조직 (10·15번) / 조직 단위 리더의 자기 조직 / 영역 리더의 모든 조직 자기 영역 /
     * 영역 리더 소속 조직의 다른 영역은 보기만 (16번). 리더·관리자만 부른다
     */
    public static final String LEADER_TASK_SQL = " AND (:isAdmin OR " + LEADER_COURSE
            + " OR t.area_id IN (:leaderAreaIds))";

    /**
     * 과정 하나 안에서 볼 수 있는 할 일 (GET /api/courses/{id}/tasks). 리더 범위 + 담당자 범위의 합집합.
     * 담당자: 내 영역(영역 없는 할 일 포함) 할 일, 내 영역이 다른 영역 열람 허용이면 전체 (운영 측 추가 답변).
     * :assigneeSees 는 「담당자 역할 + 이 과정 담당 + 폐쇄된 조직 아님」(17번)을 서비스가 계산해 넘긴다
     */
    public static final String COURSE_TASK_SQL = " AND (:isAdmin"
            + " OR (:isLeader AND (" + LEADER_COURSE + " OR t.area_id IN (:leaderAreaIds)))"
            + " OR (:assigneeSees AND (t.area_id IS NULL OR t.area_id IN (:myAreaIds) OR :canViewOtherAreas)))";

    /**
     * 볼 수 있는 과정 (GET /api/courses, /{id}). 과정 안에 볼 수 있는 할 일이 하나라도 있을 수 있는 과정.
     * 영역 리더는 자기 영역 할 일이 있는 모든 조직의 과정. 폐쇄된 조직의 과정은 담당자에게 안 보임 (17번)
     */
    public static final String COURSE_SQL = " AND (:isAdmin"
            + " OR (:isLeader AND (" + LEADER_COURSE
            + " OR EXISTS (SELECT 1 FROM task ts WHERE ts.course_id = c.id AND ts.status <> 'OBSOLETE'"
            + " AND ts.area_id IN (:leaderAreaIds))))"
            + " OR (:isAssignee AND NOT COALESCE(o.is_public, false)"
            + " AND EXISTS (SELECT 1 FROM course_area_manager cm WHERE cm.course_id = c.id AND cm.user_id = :userId)))";

    private ScopeSql() {
    }

    /** 위 조건들이 쓰는 파라미터를 모두 넣는다 */
    public static void putViewerParams(Map<String, Object> params, CurrentUser user) {
        params.put("isAdmin", user.isAdmin());
        params.put("isLeader", user.isLeader());
        params.put("isAssignee", user.hasRole(Role.ASSIGNEE));
        params.put("isAreaLeader", !user.leaderAreaIds().isEmpty());
        params.put("leaderOrgUnitIds", withNoId(user.leaderOrgUnitIds()));
        params.put("leaderAreaIds", withNoId(user.leaderAreaIds()));
        params.put("leaderOwnOrgUnitId", user.orgUnitId() == null ? NO_ID : user.orgUnitId());
        params.put("userId", user.id());
        params.put("myAreaIds", withNoId(user.areaIds()));
        params.put("canViewOtherAreas", user.canViewOtherAreas());
    }

    private static List<Long> withNoId(java.util.Collection<Long> ids) {
        List<Long> list = new ArrayList<>(ids);
        list.add(NO_ID);
        return list;
    }
}
