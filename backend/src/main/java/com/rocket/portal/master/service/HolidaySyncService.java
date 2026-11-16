package com.rocket.portal.master.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.master.dto.HolidayAdminResponses.Synced;
import com.rocket.portal.master.entity.Holiday;
import com.rocket.portal.master.entity.HolidaySource;
import com.rocket.portal.master.repository.HolidayRepository;
import com.rocket.portal.master.service.SpecialDayClient.SpecialDayException;
import com.rocket.portal.task.service.TaskGenerationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 공휴일 갱신 (06-admin-users-master.md POST /api/admin/holidays/sync, 기능 F13 「자동 갱신」, 질의응답 25번).
 * <pre>
 * 1. 특일 정보 API 에서 올해·내년 쉬는 날을 받는다 (트랜잭션 밖, 네트워크)
 * 2. 그해 API 출처 행만 맞춘다: 없어진 날 삭제, 이름 바뀐 날 변경, 새 날 추가. 회사 휴무일(MANUAL)은 그대로,
 *    같은 날에 회사 휴무일이 있으면 공휴일은 넣지 않는다 (holiday_date 유일)
 * 3. 바뀐 것이 있으면 휴무일 추가·삭제와 같게 미완료 할 일 마감을 다시 계산 (TaskGenerationService.syncHolidays)
 * 4. scheduled_job(HOLIDAY_SYNC)에 결과, 바뀐 것이 있으면 감사 로그 HOLIDAY_SYNC
 * </pre>
 * 실패하면 아무것도 바꾸지 않고(기존 목록 유지) 상태에 FAIL 과 이유를 남긴 뒤 502 HOLIDAY_SYNC_FAILED.
 * <p>
 * TODO(추후 논의): 명세서에 없어 정한 것
 * <ul>
 *   <li>받는 범위는 올해·내년 (KST). 지난 해는 바꾸지 않는다</li>
 *   <li>올해가 빈 목록이면 실패로 본다 (키·API 문제로 공휴일이 지워지는 것을 막음). 내년이 비어 있으면 발표 전으로 보고 그해는 그대로</li>
 *   <li>자동 갱신은 하루 1번, 실패하면 1시간 뒤 다시 ({@code holiday.sync.*})</li>
 * </ul>
 */
@Slf4j
@Service
public class HolidaySyncService {

    static final String SYNC_JOB = "HOLIDAY_SYNC";
    private static final String AUDIT_TARGET = "HOLIDAY";

    private final SpecialDayClient client;
    private final HolidayRepository holidays;
    private final TaskGenerationService taskGeneration;
    private final AuditLogger audit;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final Duration interval;
    private final Duration retryAfter;

    public HolidaySyncService(SpecialDayClient client, HolidayRepository holidays,
                              TaskGenerationService taskGeneration, AuditLogger audit, JdbcClient jdbc, Clock clock,
                              PlatformTransactionManager transactionManager,
                              @Value("${holiday.sync.interval:P1D}") Duration interval,
                              @Value("${holiday.sync.retry-after:PT1H}") Duration retryAfter) {
        this.client = client;
        this.holidays = holidays;
        this.taskGeneration = taskGeneration;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.interval = interval;
        this.retryAfter = retryAfter;
    }

    public boolean isConfigured() {
        return client.isConfigured();
    }

    /** 바꾼 결과 */
    private record Changes(List<LocalDate> added, List<LocalDate> removed, List<LocalDate> renamed) {
        boolean any() {
            return !added.isEmpty() || !removed.isEmpty() || !renamed.isEmpty();
        }
    }

    /**
     * 지금 갱신한다. 관리자 수동 갱신과 자동 갱신이 같이 쓴다.
     *
     * @param actorId 관리자 ID, 자동 갱신은 null
     * @throws BusinessException 502 HOLIDAY_SYNC_FAILED (기존 목록 유지, 상태에 FAIL)
     */
    public Synced run(Long actorId) {
        OffsetDateTime started = OffsetDateTime.now(clock);
        int thisYear = LocalDate.now(clock.withZone(ClockConfig.KST)).getYear();

        // 1. 받기 (실패하면 아무것도 안 바꿈)
        Map<Integer, Map<LocalDate, String>> fetched = new LinkedHashMap<>();
        try {
            for (int year : List.of(thisYear, thisYear + 1)) {
                Map<LocalDate, String> days = client.holidays(year);
                if (days.isEmpty()) {
                    if (year == thisYear) {
                        throw new SpecialDayException(year + "년 공휴일을 받지 못했습니다.");
                    }
                    continue;   // 내년은 아직 발표 전일 수 있다 → 그해는 그대로
                }
                fetched.put(year, days);
            }
        } catch (SpecialDayException e) {
            throw fail(started, e.getMessage());
        }

        // 2~4. 바꾸기·재계산·기록을 한 트랜잭션으로
        try {
            return tx.execute(status -> apply(fetched, started, actorId));
        } catch (RuntimeException e) {
            log.warn("공휴일 갱신 저장 실패: {}", e.getClass().getSimpleName());
            throw fail(started, "공휴일 목록을 저장하지 못했습니다.");
        }
    }

    private Synced apply(Map<Integer, Map<LocalDate, String>> fetched, OffsetDateTime started, Long actorId) {
        // 수동·자동 갱신이 겹치면 차례로 (나중 것은 앞의 결과를 보고 다시 맞춘다)
        jdbc.sql("SELECT job_name FROM scheduled_job WHERE job_name = :job FOR UPDATE")
                .param("job", SYNC_JOB).query(String.class).optional();

        Changes c = new Changes(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (Map.Entry<Integer, Map<LocalDate, String>> e : fetched.entrySet()) {
            int year = e.getKey();
            Map<LocalDate, String> days = e.getValue();
            Map<LocalDate, Holiday> existing = new LinkedHashMap<>();
            holidays.findByHolidayDateBetweenOrderByHolidayDateAscIdAsc(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
                    .forEach(h -> existing.putIfAbsent(h.getHolidayDate(), h));

            for (Holiday h : existing.values()) {
                if (h.getSource() != HolidaySource.API) {
                    continue;   // 회사 휴무일은 건드리지 않는다
                }
                String name = days.get(h.getHolidayDate());
                if (name == null) {
                    holidays.delete(h);
                    c.removed().add(h.getHolidayDate());
                } else if (!name.equals(h.getName())) {
                    h.rename(name);
                    c.renamed().add(h.getHolidayDate());
                }
            }
            days.forEach((date, name) -> {
                if (!existing.containsKey(date)) {
                    holidays.save(Holiday.fromApi(date, name));
                    c.added().add(date);
                }
            });
        }
        holidays.flush();

        int recalculated = c.any() ? taskGeneration.syncHolidays() : 0;
        OffsetDateTime finished = OffsetDateTime.now(clock);
        String message = "추가 " + c.added().size() + " · 삭제 " + c.removed().size()
                + " · 이름 변경 " + c.renamed().size() + " · 마감 재계산 " + recalculated;
        record(started, finished, "SUCCESS", message);
        if (c.any()) {
            Map<String, Object> changes = new LinkedHashMap<>();
            changes.put("added", c.added().size());
            changes.put("removed", c.removed().size());
            changes.put("renamed", c.renamed().size());
            changes.put("addedDates", c.added().stream().map(LocalDate::toString).toList());
            changes.put("removedDates", c.removed().stream().map(LocalDate::toString).toList());
            changes.put("renamedDates", c.renamed().stream().map(LocalDate::toString).toList());
            changes.put("recalculatedTasks", recalculated);
            audit.log(AuditAction.HOLIDAY_SYNC, AUDIT_TARGET, null, actorId, changes);
        }
        return new Synced("SUCCESS", c.added().size(), c.removed().size(),
                finished.atZoneSameInstant(ClockConfig.KST).toOffsetDateTime(), recalculated);
    }

    /** 실패 기록은 트랜잭션 밖에서 (예외로 되돌려지지 않게) */
    private BusinessException fail(OffsetDateTime started, String reason) {
        String message = reason + " 기존 목록을 유지합니다.";
        record(started, OffsetDateTime.now(clock), "FAIL", message);
        return new BusinessException(ErrorCode.HOLIDAY_SYNC_FAILED, message);
    }

    private void record(OffsetDateTime started, OffsetDateTime finished, String status, String message) {
        jdbc.sql("""
                        UPDATE scheduled_job
                           SET last_run_date = :date, last_started_at = :started, last_finished_at = :finished,
                               last_status = :status, last_message = :message
                         WHERE job_name = :job""")
                .param("date", finished.atZoneSameInstant(ClockConfig.KST).toLocalDate())
                .param("started", started).param("finished", finished)
                .param("status", status).param("message", message).param("job", SYNC_JOB)
                .update();
    }

    // ------------------------------------------------------------------ 자동 갱신

    /**
     * 갱신할 때면 갱신한다 ({@code HolidaySyncScheduler} 가 1시간마다 부른다).
     * 키가 없으면 아무것도 안 함(수동 갱신만 실패로 남김). 마지막 성공 뒤 interval, 실패 뒤 retryAfter 가 지났으면 실행.
     */
    public void runIfDue() {
        if (!client.isConfigured()) {
            return;
        }
        record Last(OffsetDateTime finishedAt, String status) {
        }
        Last last = jdbc.sql("SELECT last_finished_at, last_status FROM scheduled_job WHERE job_name = :job")
                .param("job", SYNC_JOB)
                .query((rs, n) -> new Last(rs.getObject("last_finished_at", OffsetDateTime.class),
                        rs.getString("last_status")))
                .optional().orElse(new Last(null, null));
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (last.finishedAt() != null) {
            Duration wait = "SUCCESS".equals(last.status()) ? interval : retryAfter;
            if (now.isBefore(last.finishedAt().plus(wait))) {
                return;
            }
        }
        try {
            Synced result = run(null);
            log.info("공휴일 자동 갱신: 추가 {} · 삭제 {} · 마감 재계산 {}",
                    result.added(), result.removed(), result.recalculatedTasks());
        } catch (BusinessException e) {
            log.warn("공휴일 자동 갱신 실패: {}", e.getMessage());
        }
    }
}
