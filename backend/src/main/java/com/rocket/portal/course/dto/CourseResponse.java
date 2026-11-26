package com.rocket.portal.course.dto;

import com.rocket.portal.course.entity.CourseStatus;
import com.rocket.portal.course.entity.LengthType;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 관리용 과정 (README Course 객체).
 *
 * @param status    오늘 기준 UPCOMING / ONGOING / ENDED
 * @param progress  0~100. 마감이 지난 할 일 중 완료 비율 (상시 업무 제외)
 * @param assignees 영역 이름 → 담당자 (영역 순서대로, 담당자 없는 영역은 빈 배열)
 * @param warnings  UNASSIGNED_AREA:영역 / UNKNOWN_USER:이메일 / INACTIVE_USER:이메일
 */
public record CourseResponse(
        Long id,
        String externalKey,
        String business,
        String name,
        LocalDate startDate,
        LocalDate endDate,
        Integer capacity,
        LengthType lengthType,
        String orgUnit,
        CourseStatus status,
        int progress,
        Map<String, List<Assignee>> assignees,
        List<String> warnings
) {

    /**
     * @param name   시스템에 없는 사람이면 null
     * @param exists 시스템 사용자와 연결되어 있는지
     */
    public record Assignee(String email, String name, boolean exists) {
    }
}
