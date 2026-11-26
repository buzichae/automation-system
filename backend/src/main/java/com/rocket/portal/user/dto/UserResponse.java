package com.rocket.portal.user.dto;

import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserStatus;

import java.util.List;

/**
 * 공통 객체 User (명세서 v4 README). 이름 값은 화면 표시용으로 ID 대신 이름을 내려준다.
 *
 * @param orgUnit 소속 조직 단위 이름, 없으면 null
 * @param areas   소속 영역 이름 (영역 순서대로)
 * @param roles   역할 목록. 승인 대기·역할 없음이면 []
 */
public record UserResponse(
        Long id,
        String email,
        String name,
        UserStatus status,
        String orgUnit,
        List<String> areas,
        List<RoleResponse> roles
) {

    /**
     * @param scopeValue 조직 단위 이름 또는 영역 이름. ALL·담당자는 null
     */
    public record RoleResponse(Role role, ScopeType scopeType, String scopeValue) {
    }
}
