package com.rocket.portal.task.dto;

import com.rocket.portal.task.entity.CompletionAction;
import com.rocket.portal.user.entity.Role;

import java.time.OffsetDateTime;

/**
 * 리더 홈 처리 기록 피드 한 줄 (02-tasks.md, 구조는 명세서 제안).
 *
 * @param onBehalfOf 대신 처리했을 때 원 담당자, 아니면 null
 * @param memo       메모가 없으면 빈 문자열 (명세서 예시)
 */
public record FeedItem(
        Long logId,
        OffsetDateTime at,
        CompletionAction action,
        TaskPerson actor,
        Role actorRole,
        TaskPerson onBehalfOf,
        String memo,
        TaskRef task
) {

    /** 기록이 달린 할 일 */
    public record TaskRef(Long id, String name, String courseName) {
    }
}
