package com.rocket.portal.user.repository;

import com.rocket.portal.user.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface UserRoleRepository extends JpaRepository<UserRole, Long> {

    List<UserRole> findByUserIdOrderById(Long userId);

    List<UserRole> findByUserIdInOrderById(Collection<Long> userIds);

    /** 이 사용자를 뺀 활성 관리자 수 (마지막 관리자 보호, 06-admin-users LAST_ADMIN) */
    @Query("""
            SELECT COUNT(DISTINCT r.userId) FROM UserRole r, AppUser u
             WHERE u.id = r.userId
               AND r.role = com.rocket.portal.user.entity.Role.ADMIN
               AND u.status = com.rocket.portal.user.entity.UserStatus.ACTIVE
               AND r.userId <> :userId""")
    long countOtherActiveAdmins(Long userId);
}
