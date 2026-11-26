package com.rocket.portal.master.dto;

import com.rocket.portal.master.entity.Holiday;
import com.rocket.portal.master.entity.HolidaySource;

import java.time.LocalDate;

/** 쉬는 날 (01-auth.md GET /api/holidays). source: API(공휴일) · MANUAL(회사 휴무일 등) */
public record HolidayResponse(Long id, LocalDate date, String name, HolidaySource source) {

    public static HolidayResponse from(Holiday h) {
        return new HolidayResponse(h.getId(), h.getHolidayDate(), h.getName(), h.getSource());
    }
}
