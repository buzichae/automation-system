package com.rocket.portal.security;

import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserStatus;

import java.util.List;

/** 권한 판정 테스트용 사용자. ID 는 더미 팩과 같은 순서 (조직 단위 1~4, 영역 1~3, 조직 단위 4 = 폐쇄된 조직) */
final class TestUsers {

    static final long ORG_1 = 1, ORG_2 = 2, ORG_CLOSED = 4;
    static final long AREA_1 = 1, AREA_2 = 2, AREA_3 = 3;

    private TestUsers() {
    }

    static CurrentUser user(Long orgUnitId, RoleGrant... roles) {
        return new CurrentUser(100L, "u@example.com", UserStatus.ACTIVE, orgUnitId, List.of(roles));
    }

    static RoleGrant admin() {
        return new RoleGrant(Role.ADMIN, ScopeType.ALL, null);
    }

    static RoleGrant orgLeader(long orgUnitId) {
        return new RoleGrant(Role.LEADER, ScopeType.ORG_UNIT, orgUnitId);
    }

    static RoleGrant areaLeader(long areaId) {
        return new RoleGrant(Role.LEADER, ScopeType.AREA, areaId);
    }

    static RoleGrant assignee() {
        return new RoleGrant(Role.ASSIGNEE, null, null);
    }
}
