package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.Setting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettingRepository extends JpaRepository<Setting, Long> {
}
