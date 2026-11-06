package com.rocket.portal.security;

import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;

/**
 * 역할 한 줄 (user_role 한 행의 값). scopeValue 는 조직 단위 ID 또는 영역 ID.
 */
public record RoleGrant(Role role, ScopeType scopeType, Long scopeValue) {

    boolean isLeaderOf(ScopeType type) {
        return role == Role.LEADER && scopeType == type;
    }
}
