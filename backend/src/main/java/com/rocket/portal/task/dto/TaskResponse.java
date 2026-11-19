package com.rocket.portal.task.dto;

import com.rocket.portal.task.entity.TaskDisplayStatus;

import java.time.LocalDate;
import java.util.List;

/**
 * 할 일 목록 한 줄 (README 공통 객체 Task). 상세({@link TaskDetailResponse})는 이것에 처리 기록·버튼 권한 등을 더한 것.
 *
 * @param canConfirm 지금 리더 확인을 할 수 있는지 (상세 permissions.canConfirm 과 같은 이름·판정). 영역 리더가 보기만 하는
 *                   같은 조직 다른 영역 할 일은 확인 대기여도 false (16번). 리더·관리자 역할이 없으면 항상 false
 * @param canResolveAttention 지금 확인 필요 해결 표시를 할 수 있는지 (상세 permissions.canResolveAttention 과 같은 판정).
 *                   needsAttention 이고 확인 범위일 때만 true (23번). 담당자는 항상 false
 * @param assignees 담당자가 없는 영역의 할 일이면 빈 목록 (20번)
 * @param owner     공통 업무(영역 없는 할 일)를 맡은 사람. 없으면 null (운영 측 답변 11/16)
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
        boolean canConfirm,
        boolean canResolveAttention,
        List<TaskPerson> assignees,
        TaskPerson owner
) {
}
