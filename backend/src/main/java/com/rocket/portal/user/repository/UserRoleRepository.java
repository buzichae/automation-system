package com.rocket.portal.user.repository;

import com.rocket.portal.user.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserRoleRepository extends JpaRepository<UserRole, Long> {

    List<UserRole> findByUserIdOrderById(Long userId);
}
