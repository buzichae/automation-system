package com.rocket.portal.user.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * PUT /api/admin/users/{id}/roles 요청. 역할 줄을 <b>통째로 교체</b>한다.
 *
 * @param roles 새 역할 줄 전체. 빈 배열이면 역할을 모두 뺀다
 */
public record RolesRequest(
        @NotNull(message = "역할 목록을 입력해 주세요.") List<@NotNull(message = "역할 줄이 비어 있습니다.") @Valid RoleRequest> roles
) {
}
