package com.rocket.portal.master.service;

import com.rocket.portal.master.entity.Holiday;
import com.rocket.portal.master.repository.HolidayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 마감 계산에 쓰는 쉬는 날 (공휴일·대체공휴일·회사 휴무일). 토·일은 계산기가 따로 본다.
 */
@Service
@RequiredArgsConstructor
public class HolidayService {

    private final HolidayRepository holidays;

    /** 날짜 → 이름 (같은 날이 두 번 있으면 먼저 넣은 이름) */
    @Transactional(readOnly = true)
    public Map<LocalDate, String> holidays() {
        Map<LocalDate, String> result = new HashMap<>();
        for (Holiday h : holidays.findAll(Sort.by("id"))) {
            result.putIfAbsent(h.getHolidayDate(), h.getName());
        }
        return result;
    }
}
