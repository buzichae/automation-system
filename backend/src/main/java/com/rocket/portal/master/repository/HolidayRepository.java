package com.rocket.portal.master.repository;

import com.rocket.portal.master.entity.Holiday;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HolidayRepository extends JpaRepository<Holiday, Long> {

    /** 기간 안의 쉬는 날 (양 끝 포함), 날짜순 */
    List<Holiday> findByHolidayDateBetweenOrderByHolidayDateAscIdAsc(LocalDate from, LocalDate to);

    /** 날짜는 유일 (UNIQUE INDEX holiday(holiday_date)) */
    boolean existsByHolidayDate(LocalDate date);
}
