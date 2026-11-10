package com.rocket.portal.task.dto;

import com.rocket.portal.task.entity.TaskDisplayStatus;

import java.time.LocalDate;
import java.util.List;

/**
 * 할 일 목록 한 줄 (README 공통 객체 Task). 상세({@link TaskDetailResponse})는 이것에 처리 기록·버튼 권한 등을 더한 것.
 *
 * @param assignees 담당자가 없는 영역의 할 일이면 빈 목록 (20번)
 */
public record TaskResponse(
        Long id,
        Long courseId,
        String courseKey,
        String courseName,
        String templateKey,
        String name,
        String stage,
        String area,
        List<String> tags,
        int cycleNo,
        LocalDate baseDate,
        Integer offsetDays,
        LocalDate rawDate,
        LocalDate dueDate,
        String shiftReason,
        TaskDisplayStatus status,
        boolean reviewRequired,
        boolean isDone,
        boolean isConfirmed,
        boolean needsAttention,
        List<TaskPerson> assignees
) {
}
