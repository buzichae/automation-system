package com.rocket.portal.alert.service;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.master.service.HolidayService;
import com.rocket.portal.schedule.BusinessDayCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * 하루 1회 알림 작업 실행 판단 (scheduled_job ALERT_DIGEST). 스케줄러가 1분마다 부른다.
 * <pre>
 * 영업일이 아니면           안 보냄 (기한 지남은 매 영업일)
 * 설정 시각(KST) 전이면     안 보냄
 * 오늘 이미 돌았으면         안 보냄 (last_run_date = 오늘). 단 실패(FAIL)였으면 {@link #RETRY_AFTER} 뒤 다시 보냄
 *                          (보낸 사람·할 일은 alert 표로 걸러서 실패한 사람만 다시 감)
 * 그 외                    지금 보냄 → 서버가 꺼져 있다 늦게 켜져도 그날 안이면 바로 보냄 (놓친 실행 재실행)
 * </pre>
 * 시작할 때 scheduled_job 을 RUNNING 으로 바꾸는 UPDATE 하나로 자리를 잡아 같은 DB 에서 두 번 돌지 않게 한다.
 * RUNNING 인 채로 {@link #STALE_AFTER} 가 지나면(도중에 서버가 꺼짐) 다시 잡을 수 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertJobRunner {

    static final String JOB = "ALERT_DIGEST";
    static final Duration STALE_AFTER = Duration.ofHours(1);
    static final Duration RETRY_AFTER = Duration.ofMinutes(10);

    private final JdbcClient jdbc;
    private final HolidayService holidayService;
    private final AlertDigestService digest;
    private final Clock clock;

    /** 지금 보낼 때면 보내고 결과를, 아니면 빈 값 */
    public Optional<AlertDigestService.Result> runIfDue() {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(ClockConfig.KST);
        LocalDate today = now.toLocalDate();
        if (!new BusinessDayCalculator(holidayService.holidays()).isBusinessDay(today)) {
            return Optional.empty();
        }
        LocalTime sendTime = jdbc.sql("SELECT alert_send_time FROM setting ORDER BY id LIMIT 1")
                .query(LocalTime.class).single();
        if (now.toLocalTime().isBefore(sendTime)) {
            return Optional.empty();
        }
        OffsetDateTime started = now.toOffsetDateTime();
        int claimed = jdbc.sql("""
                        UPDATE scheduled_job
                           SET last_status = 'RUNNING', last_started_at = :now, last_message = NULL
                         WHERE job_name = :job
                           AND (last_run_date IS NULL OR last_run_date < :today
                                OR (last_status = 'FAIL' AND last_finished_at < :retryBefore))
                           AND (last_status IS DISTINCT FROM 'RUNNING' OR last_started_at < :staleBefore)""")
                .param("now", started).param("job", JOB).param("today", today)
                .param("staleBefore", started.minus(STALE_AFTER)).param("retryBefore", started.minus(RETRY_AFTER))
                .update();
        if (claimed == 0) {
            return Optional.empty();
        }

        AlertDigestService.Result result;
        try {
            result = digest.run(today);
        } catch (RuntimeException e) {
            log.error("알림 작업 오류", e);
            result = new AlertDigestService.Result(0, 0, 0, "알림 작업 중 오류가 났습니다. (" + e.getClass().getSimpleName() + ")");
        }
        jdbc.sql("""
                        UPDATE scheduled_job
                           SET last_run_date = :today, last_finished_at = :now, last_status = :status, last_message = :message
                         WHERE job_name = :job""")
                .param("today", today).param("now", OffsetDateTime.now(clock))
                .param("status", result.success() ? "SUCCESS" : "FAIL").param("message", result.message())
                .param("job", JOB)
                .update();
        log.info("알림 작업 {}: {}", result.success() ? "완료" : "실패", result.message());
        return Optional.of(result);
    }
}
