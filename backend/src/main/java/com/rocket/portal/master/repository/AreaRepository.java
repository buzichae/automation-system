package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.Area;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface AreaRepository extends JpaRepository<Area, Long> {

    /** 이름은 유일 (UNIQUE INDEX area(name)) */
    Optional<Area> findByName(String name);

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, Long id);

    /** code 는 유일 (UNIQUE INDEX area(code)) */
    boolean existsByCode(String code);

    /** 새로 등록할 때 순서를 안 주면 맨 뒤로 */
    @Query("SELECT COALESCE(MAX(a.sortOrder), 0) FROM Area a")
    int maxSortOrder();
}
