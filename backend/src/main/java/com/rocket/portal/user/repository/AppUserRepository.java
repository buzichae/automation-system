package com.rocket.portal.user.repository;

import com.rocket.portal.user.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long>, JpaSpecificationExecutor<AppUser> {

    /** 이메일은 소문자로 저장한다 → 찾을 때도 소문자로 넘길 것 */
    Optional<AppUser> findByEmail(String email);

    /** 여러 이메일을 한 번에 (소문자로 넘길 것) */
    List<AppUser> findByEmailIn(Collection<String> emails);
}
