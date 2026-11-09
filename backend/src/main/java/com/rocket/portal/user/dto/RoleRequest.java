package com.rocket.portal.user.dto;

import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import jakarta.validation.constraints.NotNull;

/**
 * 역할 한 줄 { role, scopeType, scopeValue } (06-admin-users-master.md, 형식은 명세서 제안).
 *
 * @param scopeType  담당자는 null, 리더는 ORG_UNIT·AREA, 관리자는 ALL(또는 null)
 * @param scopeValue 조직 단위 이름 또는 영역 이름 (ID 가 아니라 이름). 담당자·관리자는 null
 */
public record RoleRequest(
        @NotNull(message = "역할을 입력해 주세요.") Role role,
        ScopeType scopeType,
        String scopeValue
) {
}
