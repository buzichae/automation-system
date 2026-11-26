package com.rocket.portal.user.service;

import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.user.dto.UserResponse;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserRole;
import com.rocket.portal.user.repository.AppUserRepository;
import com.rocket.portal.user.repository.UserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 공통 객체 User 만들기 (ID → 조직 단위·영역 이름) */
@Service
@RequiredArgsConstructor
public class UserProfileService {

    private final AppUserRepository users;
    private final UserRoleRepository roles;
    private final OrgUnitRepository orgUnits;
    private final AreaRepository areas;

    @Transactional(readOnly = true)
    public UserResponse profile(Long userId) {
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("사용자가 없습니다: " + userId));
        return profiles(List.of(user)).getFirst();
    }

    /**
     * 여러 사용자를 한 번에 (목록 화면). 역할·조직 단위·영역을 사용자 수와 관계없이 쿼리 몇 번으로 읽는다 (N+1 방지).
     * 결과는 넘긴 순서 그대로.
     */
    @Transactional(readOnly = true)
    public List<UserResponse> profiles(List<AppUser> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, List<UserRole>> rolesByUser = roles.findByUserIdInOrderById(
                        list.stream().map(AppUser::getId).toList()).stream()
                .collect(Collectors.groupingBy(UserRole::getUserId));

        // 이름이 필요한 ID 를 모아 한 번에 읽는다
        Set<Long> orgUnitIds = new HashSet<>();
        Set<Long> areaIds = new HashSet<>();
        for (AppUser user : list) {
            areaIds.addAll(user.getAreaIds());
            if (user.getOrgUnitId() != null) {
                orgUnitIds.add(user.getOrgUnitId());
            }
        }
        for (List<UserRole> userRoles : rolesByUser.values()) {
            for (UserRole r : userRoles) {
                if (r.getScopeType() == ScopeType.ORG_UNIT && r.getScopeValue() != null) {
                    orgUnitIds.add(r.getScopeValue());
                } else if (r.getScopeType() == ScopeType.AREA && r.getScopeValue() != null) {
                    areaIds.add(r.getScopeValue());
                }
            }
        }
        Map<Long, OrgUnit> orgUnitById = orgUnits.findAllById(orgUnitIds).stream()
                .collect(Collectors.toMap(OrgUnit::getId, Function.identity()));
        Map<Long, Area> areaById = areas.findAllById(areaIds).stream()
                .collect(Collectors.toMap(Area::getId, Function.identity()));

        return list.stream()
                .map(u -> toResponse(u, rolesByUser.getOrDefault(u.getId(), List.of()), orgUnitById, areaById))
                .toList();
    }

    private static UserResponse toResponse(AppUser user, List<UserRole> userRoles,
                                           Map<Long, OrgUnit> orgUnitById, Map<Long, Area> areaById) {
        List<String> myAreas = user.getAreaIds().stream()
                .map(areaById::get)
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(Area::getSortOrder).thenComparing(Area::getId))
                .map(Area::getName)
                .toList();

        List<UserResponse.RoleResponse> roleResponses = userRoles.stream()
                .map(r -> new UserResponse.RoleResponse(r.getRole(), r.getScopeType(),
                        scopeName(r, orgUnitById, areaById)))
                .toList();

        OrgUnit orgUnit = user.getOrgUnitId() == null ? null : orgUnitById.get(user.getOrgUnitId());
        return new UserResponse(user.getId(), user.getEmail(), user.getName(), user.getStatus(),
                orgUnit == null ? null : orgUnit.getName(), myAreas, roleResponses);
    }

    private static String scopeName(UserRole r, Map<Long, OrgUnit> orgUnitById, Map<Long, Area> areaById) {
        if (r.getScopeType() == ScopeType.ORG_UNIT) {
            OrgUnit o = orgUnitById.get(r.getScopeValue());
            return o == null ? null : o.getName();
        }
        if (r.getScopeType() == ScopeType.AREA) {
            Area a = areaById.get(r.getScopeValue());
            return a == null ? null : a.getName();
        }
        return null;
    }
}
