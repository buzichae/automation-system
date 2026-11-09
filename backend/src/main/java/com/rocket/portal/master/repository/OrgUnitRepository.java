package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.OrgUnit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrgUnitRepository extends JpaRepository<OrgUnit, Long> {

    /** 이름은 유일 (UNIQUE INDEX org_unit(name)) */
    Optional<OrgUnit> findByName(String name);
}
