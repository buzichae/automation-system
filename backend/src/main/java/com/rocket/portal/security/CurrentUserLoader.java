package com.rocket.portal.security;

import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import com.rocket.portal.user.repository.UserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** 세션의 사용자 ID → 지금 DB 상태 기준의 {@link CurrentUser} */
@Service
@RequiredArgsConstructor
public class CurrentUserLoader {

    private final AppUserRepository users;
    private final UserRoleRepository roles;

    @Transactional(readOnly = true)
    public Optional<CurrentUser> load(Long userId) {
        return users.findById(userId).map(this::toCurrentUser);
    }

    private CurrentUser toCurrentUser(AppUser user) {
        return new CurrentUser(user.getId(), user.getEmail(), user.getStatus(), user.getOrgUnitId(),
                roles.findByUserIdOrderById(user.getId()).stream()
                        .map(r -> new RoleGrant(r.getRole(), r.getScopeType(), r.getScopeValue()))
                        .toList());
    }
}
