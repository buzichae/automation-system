package com.rocket.portal.user.repository;

import com.rocket.portal.user.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    /** 이메일은 소문자로 저장한다 → 찾을 때도 소문자로 넘길 것 */
    Optional<AppUser> findByEmail(String email);
}
