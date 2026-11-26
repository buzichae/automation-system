package com.rocket.portal.common.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 감사 로그 남기기 (audit_log). 추가만 하고 수정·삭제하지 않는다 (CLAUDE.md 「기록은 지우지 않음」).
 * <p>
 * 호출한 서비스와 <b>같은 트랜잭션</b>에서 쓴다 → 업무 변경이 롤백되면 감사 로그도 함께 롤백.
 *
 * @see AuditAction
 */
@Component
@RequiredArgsConstructor
public class AuditLogger {

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    /**
     * @param changes 변경 내용. 보통 {@code {"before": ..., "after": ...}}. 비밀값·질문 원문은 넣지 않는다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void log(AuditAction action, String targetType, Long targetId, Long actorId, Map<String, ?> changes) {
        jdbc.sql("""
                        INSERT INTO audit_log (action, target_type, target_id, actor_id, acted_at, changes)
                        VALUES (:action, :targetType, :targetId, :actorId, :actedAt, CAST(:changes AS jsonb))""")
                .param("action", action.name())
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("actorId", actorId)
                .param("actedAt", OffsetDateTime.now(clock))
                .param("changes", changes == null ? null : jsonMapper.writeValueAsString(changes))
                .update();
    }
}
