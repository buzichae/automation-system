package com.rocket.portal.task.service;

import com.rocket.portal.master.service.HolidayService;
import com.rocket.portal.schedule.BusinessDayCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;

/** 오늘·공휴일·임박 기준(설정)을 읽어 {@link TaskStatusCalculator} 를 만든다. 요청마다 새로 만든다 */
@Service
@RequiredArgsConstructor
public class TaskStatusService {

    static final int DEFAULT_DUE_SOON_BUSINESS_DAYS = 3;

    private final HolidayService holidayService;
    private final JdbcClient jdbc;
    private final Clock clock;

    public TaskStatusCalculator calculator() {
        return calculator(LocalDate.now(clock));
    }

    /** 기준일을 정해 계산 (내 할 일 date 파라미터) */
    public TaskStatusCalculator calculator(LocalDate today) {
        int dueSoon = jdbc.sql("SELECT due_soon_business_days FROM setting ORDER BY id LIMIT 1")
                .query(Integer.class).optional().orElse(DEFAULT_DUE_SOON_BUSINESS_DAYS);
        return new TaskStatusCalculator(new BusinessDayCalculator(holidayService.holidays()), today, dueSoon);
    }
}
