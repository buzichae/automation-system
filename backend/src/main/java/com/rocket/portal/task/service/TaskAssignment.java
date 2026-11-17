package com.rocket.portal.task.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 「이 사람이 이 할 일의 담당자인가」 판정을 한곳에 모은다. 할 일에는 담당자 칸이 없고
 * 과정 × 영역 담당자(course_area_manager)가 그 영역 할 일을 맡는다 (질의응답 19번).
 * <pre>
 * 영역이 있는 할 일   → 그 과정·그 영역의 담당자
 * 영역이 없는 할 일   → 그 과정의 담당자 누구나 (과정 공통 업무로 봄, TaskScopePolicy 임시안과 같음).
 *                      단 맡은 사람(task.owner_id)이 있으면 그 사람만 (운영 측 답변 11/16)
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
            (EXISTS (SELECT 1 FROM course_area_manager cam
                      WHERE cam.course_id = t.course_id
                        AND (t.area_id IS NULL OR cam.area_id = t.area_id)
                        AND cam.user_id = :userId)
             AND (t.owner_id IS NULL OR t.owner_id = :userId))""";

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
     * 영역 없는 할 일은 맡은 사람, 없으면 과정의 첫 담당자. 시스템에 없는 이메일만 있거나 담당자가 없으면 null.
     */
    public Long firstAssigneeId(long courseId, Long areaId, Long ownerId) {
        if (ownerId != null) {
            return ownerId;
        }
        String areaCondition = areaId == null ? "" : " AND area_id = :areaId";
        var query = jdbc.sql("SELECT user_id FROM course_area_manager WHERE course_id = :courseId" + areaCondition
                        + " AND user_id IS NOT NULL ORDER BY id LIMIT 1")
                .param("courseId", courseId);
        if (areaId != null) {
            query = query.param("areaId", areaId);
        }
        return query.query(Long.class).optional().orElse(null);
    }

    /**
     * 이 과정 담당자 중 이메일이 같은 활성 사용자 ID (공통 업무를 맡길 수 있는 사람). 없으면 null
     */
    public Long activeCourseAssigneeId(long courseId, String email) {
        return jdbc.sql("""
                        SELECT u.id FROM course_area_manager cam JOIN app_user u ON u.id = cam.user_id
                         WHERE cam.course_id = :courseId AND lower(cam.email) = lower(:email) AND u.status = 'ACTIVE'
                         LIMIT 1""")
                .param("courseId", courseId).param("email", email)
                .query(Long.class).optional().orElse(null);
    }

    /**
     * 과정 담당에서 빠진 사람이 맡고 있던 공통 업무를 비운다 (다시 과정 담당자 모두의 일로).
     * 담당 배정을 바꾼 뒤(flush 뒤) 부른다. 미완료 할 일만 (완료 기록의 맡은 사람은 그대로)
     */
    public void releaseOwnersNotAssigned(long courseId) {
        jdbc.sql("""
                        UPDATE task t SET owner_id = NULL, version = version + 1, updated_at = now()
                         WHERE t.course_id = :courseId AND t.owner_id IS NOT NULL AND t.status = 'TODO'
                           AND NOT EXISTS (SELECT 1 FROM course_area_manager cam
                                            WHERE cam.course_id = t.course_id AND cam.user_id = t.owner_id)""")
                .param("courseId", courseId).update();
    }

    /** 이 과정의 담당자인지 (보기 권한) */
    public boolean isCourseAssignee(long courseId, long userId) {
        return jdbc.sql("SELECT " + COURSE_ASSIGNED_SQL + " FROM course c WHERE c.id = :courseId")
                .param("courseId", courseId).param("userId", userId)
                .query(Boolean.class).optional().orElse(false);
    }
}
