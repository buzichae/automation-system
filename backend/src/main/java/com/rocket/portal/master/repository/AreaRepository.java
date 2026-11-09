package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.Area;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AreaRepository extends JpaRepository<Area, Long> {

    /** 이름은 유일 (UNIQUE INDEX area(name)) */
    Optional<Area> findByName(String name);
}
