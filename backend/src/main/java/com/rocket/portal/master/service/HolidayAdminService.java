package com.rocket.portal.master.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.master.dto.HolidayAdminResponses.Created;
import com.rocket.portal.master.dto.HolidayAdminResponses.Deleted;
import com.rocket.portal.master.dto.HolidayAdminResponses.Impact;
import com.rocket.portal.master.dto.HolidayAdminResponses.SyncStatus;
import com.rocket.portal.master.dto.HolidayRequest;
import com.rocket.portal.master.entity.Holiday;
import com.rocket.portal.master.entity.HolidaySource;
import com.rocket.portal.master.repository.HolidayRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.task.service.TaskGenerationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 휴무일 관리 (06-admin-users-master.md /api/admin/holidays, 질의응답 25번). 관리자 전용.
 * <p>
 * 회사 휴무일을 추가·삭제하면 같은 트랜잭션에서 미완료 할 일의 마감을 다시 계산한다
 * ({@link TaskGenerationService#syncHolidays()}: 아직 마감이 지나지 않은 미완료만, 완료는 그대로).
 * <p>
 * 공공데이터포털 공휴일 갱신은 아직 연결하지 않았다(외부 API 연결은 다음 작업).
 * 지금은 갱신을 부르면 실패로 기록하고 502 를 돌려주며, 기존 공휴일은 그대로 둔다.
 */
@Service
public class HolidayAdminService {

    /** scheduled_job 의 공휴일 갱신 작업 이름 (V1 마이그레이션에서 넣은 행) */
    static final String SYNC_JOB = "HOLIDAY_SYNC";
    private static final String AUDIT_TARGET = "HOLIDAY";

    private final HolidayRepository holidays;
    private final HolidayService holidayService;
    private final TaskGenerationService taskGeneration;
    private final AuditLogger audit;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final boolean keyConfigured;

    public HolidayAdminService(HolidayRepository holidays, HolidayService holidayService,
                               TaskGenerationService taskGeneration, AuditLogger audit, JdbcClient jdbc, Clock clock,
                               @Value("${holiday.api-key:}") String apiKey) {
        this.holidays = holidays;
        this.holidayService = holidayService;
        this.taskGeneration = taskGeneration;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
        this.keyConfigured = apiKey != null && !apiKey.isBlank();
    }

    /**
     * 휴무일 영향 미리보기 (GET /api/admin/holidays/impact). 저장하지 않는다.
     * 그날이 쉬는 날이 아니면 「쉬는 날이 되면」, 이미 쉬는 날이면 「풀리면」 마감이 바뀌는 미완료 할 일 수.
     */
    @Transactional(readOnly = true)
    public Impact impact(CurrentUser admin, LocalDate date) {
        RolePolicy.requireAdmin(admin);
        Map<LocalDate, String> after = new HashMap<>(holidayService.holidays());
        boolean holiday = after.containsKey(date);
        if (holiday) {
            after.remove(date);
        } else {
            after.put(date, "회사 휴무일");
        }
        return new Impact(date, holiday, taskGeneration.previewHolidays(after));
    }

    /** 회사 휴무일 추가 (POST /api/admin/holidays) + 마감 다시 계산 */
    @Transactional
    public Created create(CurrentUser admin, HolidayRequest request) {
        RolePolicy.requireAdmin(admin);
        if (holidays.existsByHolidayDate(request.date())) {
            throw new BusinessException(ErrorCode.HOLIDAY_DUPLICATE);
        }
        Holiday h = holidays.saveAndFlush(Holiday.manual(request.date(), request.name().strip()));
        int recalculated = taskGeneration.syncHolidays();
        audit.log(AuditAction.HOLIDAY_CREATE, AUDIT_TARGET, h.getId(), admin.id(), auditChanges(h, recalculated));
        return Created.of(h, recalculated);
    }

    /** 회사 휴무일 삭제 (DELETE /api/admin/holidays/{id}) + 마감 다시 계산. 공휴일(API)은 403 */
    @Transactional
    public Deleted delete(CurrentUser admin, Long id) {
        RolePolicy.requireAdmin(admin);
        Holiday h = holidays.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "휴무일을 찾을 수 없습니다."));
        if (h.getSource() != HolidaySource.MANUAL) {
            throw new BusinessException(ErrorCode.HOLIDAY_READONLY);
        }
        holidays.delete(h);
        holidays.flush();
        int recalculated = taskGeneration.syncHolidays();
        audit.log(AuditAction.HOLIDAY_DELETE, AUDIT_TARGET, h.getId(), admin.id(), auditChanges(h, recalculated));
        return new Deleted(h.getId(), h.getHolidayDate(), recalculated);
    }

    /**
     * 공휴일 갱신 (POST /api/admin/holidays/sync).
     * TODO(공휴일 API 연결): 공공데이터포털 특일 정보 API 를 불러 API 출처 행만 바꾸고 syncHolidays() 로 마감을 다시 계산.
     * 지금은 연결 전이라 실패로 기록하고 502 (기존 목록 유지). 트랜잭션 없이 기록해 예외로 되돌려지지 않게 한다.
     */
    public void sync(CurrentUser admin) {
        RolePolicy.requireAdmin(admin);
        String message = keyConfigured
                ? "공휴일 API 연결이 아직 준비되지 않았습니다. 기존 목록을 유지합니다."
                : "공휴일 API 키가 설정되지 않았습니다. 기존 목록을 유지합니다.";
        OffsetDateTime now = OffsetDateTime.now(clock);
        jdbc.sql("""
                        UPDATE scheduled_job
                           SET last_started_at = :now, last_finished_at = :now, last_status = 'FAIL', last_message = :message
                         WHERE job_name = :job""")
                .param("now", now).param("message", message).param("job", SYNC_JOB)
                .update();
        throw new BusinessException(ErrorCode.HOLIDAY_SYNC_FAILED, message);
    }

    /** 공휴일 갱신 상태 (GET /api/admin/holidays/sync-status). 키는 설정 여부만 알려 준다 */
    @Transactional(readOnly = true)
    public SyncStatus syncStatus(CurrentUser admin) {
        RolePolicy.requireAdmin(admin);
        return jdbc.sql("SELECT last_finished_at, last_status, last_message FROM scheduled_job WHERE job_name = :job")
                .param("job", SYNC_JOB)
                .query((rs, n) -> new SyncStatus(
                        rs.getObject("last_finished_at", OffsetDateTime.class),
                        resultName(rs.getString("last_status")),
                        rs.getString("last_message"),
                        keyConfigured))
                .optional()
                .orElse(new SyncStatus(null, null, null, keyConfigured));
    }

    /** DB 값(SUCCESS · FAIL · RUNNING) → 응답 값(SUCCESS · FAILED). 실행 중이거나 기록 없음은 null */
    private static String resultName(String status) {
        if ("SUCCESS".equals(status)) {
            return "SUCCESS";
        }
        return "FAIL".equals(status) ? "FAILED" : null;
    }

    private static Map<String, Object> auditChanges(Holiday h, int recalculated) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("date", h.getHolidayDate().toString());
        m.put("name", h.getName());
        m.put("recalculatedTasks", recalculated);
        return m;
    }
}
