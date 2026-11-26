package com.rocket.portal.task.entity;

import com.rocket.portal.user.entity.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

/**
 * 처리 기록 (completion_log). append only — 취소도 새 줄로 남기고 원래 기록은 지우지 않는다 (질의응답 22번).
 * task.completed_*, reviewed_* 는 이 기록의 캐시다.
 *
 * @see CompletionAction
 */
@Entity
@Table(name = "completion_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompletionLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id", nullable = false)
    private Long taskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false)
    private CompletionAction action;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    /** 처리 당시 역할. 취소 권한(한 단계 위)을 이 값으로 판단한다 */
    @Enumerated(EnumType.STRING)
    @Column(name = "actor_role", nullable = false)
    private Role actorRole;

    /** 리더·관리자가 담당자 대신 처리했을 때의 원 담당자 */
    @Column(name = "on_behalf_of_id")
    private Long onBehalfOfId;

    @Column(name = "acted_at", nullable = false)
    private OffsetDateTime actedAt;

    @Column(name = "memo")
    private String memo;

    public static CompletionLog of(long taskId, CompletionAction action, long actorId, Role actorRole,
                                   Long onBehalfOfId, OffsetDateTime at, String memo) {
        CompletionLog l = new CompletionLog();
        l.taskId = taskId;
        l.action = action;
        l.actorId = actorId;
        l.actorRole = actorRole;
        l.onBehalfOfId = onBehalfOfId;
        l.actedAt = at;
        l.memo = memo;
        return l;
    }
}
