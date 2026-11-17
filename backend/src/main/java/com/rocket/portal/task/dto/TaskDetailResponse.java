package com.rocket.portal.task.dto;

import com.rocket.portal.security.TaskActionPolicy;
import com.rocket.portal.task.entity.CompletionAction;
import com.rocket.portal.task.entity.TaskDisplayStatus;
import com.rocket.portal.user.entity.Role;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 할 일 상세 (02-tasks.md GET /api/tasks/{id}). 완료·취소·확인·메모 응답도 같은 구조.
 *
 * @param courseKey   과정 외부 키
 * @param rawDate     당기기 전 계산일 (상시는 null)
 * @param isDone      완료 여부. 확인 대기도 완료 (21번)
 * @param isConfirmed 리더 확인을 받았는지
 * @param assignees   이 할 일을 맡은 담당자 (과정 × 영역 담당자. 영역 없는 할 일은 과정 담당자 모두 = 맡을 수 있는 사람)
 * @param owner       공통 업무(영역 없는 할 일)를 맡은 사람. 없으면 null (운영 측 답변 11/16)
 * @param logs        처리 기록, 최신부터
 * @param permissions 서버가 판단한 버튼 표시 여부
 */
public record TaskDetailResponse(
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
        List<TaskPerson> assignees,
        TaskPerson owner,
        String performer,
        String system,
        LinkedDocument linkedDocument,
        List<Log> logs,
        TaskActionPolicy.Permissions permissions
) {

    public record LinkedDocument(Long id, String title) {
    }

    /** 처리 기록 한 줄. at 은 KST */
    public record Log(Long id, CompletionAction action, TaskPerson actor, Role actorRole, TaskPerson onBehalfOf,
                      OffsetDateTime at, String memo) {
    }
}
