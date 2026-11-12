package com.rocket.portal.course.dto;

import com.rocket.portal.task.dto.TaskPerson;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 일정 변경 이력 한 건 (03-courses.md GET /api/courses/{id}/changes, 구조는 명세서 제안).
 *
 * @param actor             바꾼 사람 (CSV 가져오기는 적용한 관리자). 기록에 사람이 없으면 null
 * @param changes           바뀐 값 (startDate·endDate 중 달라진 것만)
 * @param recalculatedTasks 마감을 다시 계산한 미완료 할 일 수
 * @param keptDoneTasks     그대로 둔 완료 할 일 수 (C01)
 */
public record CourseChangeResponse(
        Long id,
        OffsetDateTime at,
        TaskPerson actor,
        List<Change> changes,
        int recalculatedTasks,
        int keptDoneTasks
) {

    /** @param field startDate 또는 endDate */
    public record Change(String field, String before, String after) {
    }
}
