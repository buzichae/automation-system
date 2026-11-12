package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.Business;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface BusinessRepository extends JpaRepository<Business, Long> {

    /** 이름은 유일 (UNIQUE INDEX business(name)) */
    Optional<Business> findFirstByNameOrderById(String name);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    /** 새로 등록할 때 순서를 안 주면 맨 뒤로 */
    @Query("SELECT COALESCE(MAX(b.sortOrder), 0) FROM Business b")
    int maxSortOrder();
}
