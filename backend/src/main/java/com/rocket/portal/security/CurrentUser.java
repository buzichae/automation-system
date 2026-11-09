package com.rocket.portal.security;

import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserStatus;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 요청 하나 동안의 로그인 사용자. 요청마다 DB 에서 새로 읽는다 →
 * 승인되면 다시 로그인하지 않아도 바로 쓸 수 있고, 비활성으로 바뀌면 바로 다음 요청부터 막힌다 (질의응답 41번).
 * <p>
 * 컨트롤러에서는 {@code @AuthenticationPrincipal CurrentUser user} 로 받아 서비스로 넘긴다.
 *
 * @param orgUnitId         소속 조직 단위. 영역 리더가 「같은 조직의 다른 영역」을 볼 때 기준 (질의응답 16번)
 * @param areaIds           소속 영역 (user_area). 한 사람당 0개 또는 1개 (운영 측 답변, 더미 데이터 user13 의 영역 2개는 예시 오류)
 * @param canViewOtherAreas 소속 영역 중 하나라도 「다른 영역 열람 허용」이면 true (area.allow_cross_area_view)
 */
public record CurrentUser(Long id, String email, UserStatus status, Long orgUnitId,
                          Set<Long> areaIds, boolean canViewOtherAreas, List<RoleGrant> roles) {

    public CurrentUser {
        areaIds = Set.copyOf(areaIds);
        roles = List.copyOf(roles);
    }

    public boolean hasRole(Role role) {
        return roles.stream().anyMatch(r -> r.role() == role);
    }

    public boolean isAdmin() {
        return hasRole(Role.ADMIN);
    }

    public boolean isLeader() {
        return hasRole(Role.LEADER);
    }

    /** 조직 단위 리더로서 맡은 조직 단위 ID (여러 줄이면 합집합) */
    public Set<Long> leaderOrgUnitIds() {
        return scopeValues(ScopeType.ORG_UNIT);
    }

    /** 영역 리더로서 맡은 영역 ID (여러 줄이면 합집합) */
    public Set<Long> leaderAreaIds() {
        return scopeValues(ScopeType.AREA);
    }

    private Set<Long> scopeValues(ScopeType type) {
        return roles.stream()
                .filter(r -> r.isLeaderOf(type) && r.scopeValue() != null)
                .map(RoleGrant::scopeValue)
                .collect(Collectors.toUnmodifiableSet());
    }
}
