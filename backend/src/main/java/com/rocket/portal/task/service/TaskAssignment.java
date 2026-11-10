package com.rocket.portal.task.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 「이 사람이 이 할 일의 담당자인가」 판정을 한곳에 모은다. 할 일에는 담당자 칸이 없고
 * 과정 × 영역 담당자(course_area_manager)가 그 영역 할 일을 맡는다 (질의응답 19번).
 * <pre>
 * 영역이 있는 할 일   → 그 과정·그 영역의 담당자
 * 영역이 없는 할 일   → 그 과정의 담당자 누구나 (과정 공통 업무로 봄, TaskScopePolicy 임시안과 같음)
 * </pre>
 * 담당자가 배정되지 않은 영역의 할 일은 담당자가 없으므로 리더·관리자만 완료한다 (20번).
 * <p>
 * 목록 API 는 {@link #ASSIGNED_SQL} 를 WHERE 에 그대로 붙여 같은 기준을 쓴다 (할 일 별칭 t, 파라미터 :userId).
 */
@Component
@RequiredArgsConstructor
public class TaskAssignment {

    /** 할 일 t 의 담당자에 :userId 가 있는지 */
    public static final String ASSIGNED_SQL = """
            EXISTS (SELECT 1 FROM course_area_manager cam
                     WHERE cam.course_id = t.course_id
                       AND (t.area_id IS NULL OR cam.area_id = t.area_id)
                       AND cam.user_id = :userId)""";

    /** :userId 가 과정 c 의 담당자(어느 영역이든)인지. 할 일을 볼 수 있는지 판정에 쓴다 */
    public static final String COURSE_ASSIGNED_SQL = """
            EXISTS (SELECT 1 FROM course_area_manager cam
                     WHERE cam.course_id = c.id AND cam.user_id = :userId)""";

    private final JdbcClient jdbc;

    /** 이 할 일의 담당자인지 (완료·메모 권한) */
    public boolean isAssigned(long taskId, long userId) {
        return jdbc.sql("SELECT " + ASSIGNED_SQL + " FROM task t WHERE t.id = :taskId")
                .param("taskId", taskId).param("userId", userId)
                .query(Boolean.class).optional().orElse(false);
    }

    /**
     * 리더·관리자가 대신 처리할 때 기록할 원 담당자 (명세서 제안: onBehalfOf). 그 영역의 첫 담당자(배정 순서),
     * 영역 없는 할 일은 과정의 첫 담당자. 시스템에 없는 이메일만 있거나 담당자가 없으면 null.
     */
    public Long firstAssigneeId(long courseId, Long areaId) {
        String areaCondition = areaId == null ? "" : " AND area_id = :areaId";
        var query = jdbc.sql("SELECT user_id FROM course_area_manager WHERE course_id = :courseId" + areaCondition
                        + " AND user_id IS NOT NULL ORDER BY id LIMIT 1")
                .param("courseId", courseId);
        if (areaId != null) {
            query = query.param("areaId", areaId);
        }
        return query.query(Long.class).optional().orElse(null);
    }

    /** 이 과정의 담당자인지 (보기 권한) */
    public boolean isCourseAssignee(long courseId, long userId) {
        return jdbc.sql("SELECT " + COURSE_ASSIGNED_SQL + " FROM course c WHERE c.id = :courseId")
                .param("courseId", courseId).param("userId", userId)
                .query(Boolean.class).optional().orElse(false);
    }
}
