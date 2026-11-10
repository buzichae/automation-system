package com.rocket.portal.master.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 마감 계산에 쓰는 쉬는 날 (공휴일·대체공휴일·회사 휴무일). 토·일은 계산기가 따로 본다.
 * TODO(공휴일 API): 공휴일 엔티티·관리 API 를 만들 때 리포지토리로 바꾼다
 */
@Service
@RequiredArgsConstructor
public class HolidayService {

    private final JdbcClient jdbc;

    /** 날짜 → 이름 (같은 날이 두 번 있으면 먼저 넣은 이름) */
    @Transactional(readOnly = true)
    public Map<LocalDate, String> holidays() {
        Map<LocalDate, String> holidays = new HashMap<>();
        jdbc.sql("SELECT holiday_date, name FROM holiday ORDER BY id")
                .query(rs -> {
                    holidays.putIfAbsent(rs.getObject("holiday_date", LocalDate.class), rs.getString("name"));
                });
        return holidays;
    }
}
