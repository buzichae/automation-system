package com.rocket.portal.admin.dto;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 감사 로그 한 줄 (08-admin-system.md GET /api/admin/audit).
 *
 * @param actor   처리한 사람. 기록에 사람이 없거나 사용자가 없으면 null
 * @param detail  대상을 사람이 읽을 수 있게 줄인 글 (과정 「외부 키 과정명」, 할 일 「과정명 · 할 일명」 등)
 * @param changes 저장한 변경 내용 그대로 (명세서에 없는 추가 필드)
 */
public record AuditLogResponse(Long id, OffsetDateTime at, Actor actor, String action, String targetType,
                               Long targetId, String detail, Map<String, Object> changes) {

    public record Actor(String email, String name) {
    }
}
