package com.rocket.portal.master;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.rocket.portal.task.service.TaskGenerationService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 휴무일 관리 /api/admin/holidays (06-admin-users-master.md, 질의응답 25번).
 * 오늘은 2026-11-09(월) KST 로 고정. 진행 중 과정은 2026-11-02(월) 시작.
 * <pre>
 * 템플릿 1  시작일 + 18일 = 11-20(금)  미완료   ← 휴무일 영향을 받는 할 일
 * 템플릿 2  시작일 + 3일  = 11-05(목)  미완료   ← 이미 마감이 지나서 그대로
 * 템플릿 3  시작일 + 18일 = 11-20(금)  완료     ← 완료는 그대로
 * </pre>
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + AdminHolidayApiTest.PASSWORD,
        "holiday.api-key="
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AdminHolidayApiTest.ClockOverride.class})
class AdminHolidayApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";

    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");
    private static final long RUNNING = 1, ENDED = 2;
    private static final long TEMPLATE_1 = 1, TEMPLATE_2 = 2, TEMPLATE_3 = 3;
    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private TaskGenerationService taskGeneration;
    @Autowired
    private MutableClock clock;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockOverride {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(TODAY, ClockConfig.KST);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(TODAY);
        reset.reset();
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1);
                INSERT INTO business (name) VALUES ('사업 1');
                INSERT INTO course (business_id, external_key, name, start_date, end_date, length_type, org_unit_id)
                    VALUES (1, 'C-1', '진행 중 과정', '2026-11-02', '2026-12-31', 'SHORT', 1),
                           (1, 'C-2', '끝난 과정', '2026-09-01', '2026-10-30', 'SHORT', 1);
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, tags, base_date_type,
                                           requires_leader_check, sort_order)
                    VALUES (1, 'T1', '할 일 1', '운영', 1, '[]', 'START_DATE', false, 1),
                           (1, 'T2', '할 일 2', '운영', 1, '[]', 'START_DATE', false, 2),
                           (1, 'T3', '할 일 3', '운영', 1, '[]', 'START_DATE', false, 3);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days)
                    VALUES (1, 'DEFAULT', '', 18), (2, 'DEFAULT', '', 3), (3, 'DEFAULT', '', 18);
                INSERT INTO holiday (holiday_date, name, source) VALUES ('2026-12-25', '공휴일 1', 'API');
                """).update();
        taskGeneration.generateForNewCourse(RUNNING);
        taskGeneration.generateForNewCourse(ENDED);
        jdbc.sql("UPDATE task SET status = 'DONE', completed_by = 1, completed_at = now() WHERE course_id = :c AND template_id = :t")
                .param("c", RUNNING).param("t", TEMPLATE_3).update();
    }

    // ------------------------------------------------------------------ 도우미

    /** 프론트와 같은 방식의 CSRF: XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 같이 보낸다 */
    private static RequestPostProcessor xsrf() {
        return request -> {
            String token = UUID.randomUUID().toString();
            List<Cookie> cookies = new ArrayList<>(request.getCookies() == null ? List.of() : Arrays.asList(request.getCookies()));
            cookies.add(new Cookie("XSRF-TOKEN", token));
            request.setCookies(cookies.toArray(Cookie[]::new));
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }

    private Cookie loginAs(String email) throws Exception {
        Cookie session = mvc.perform(post("/api/auth/login").with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
        assertThat(session).as("SESSION 쿠키").isNotNull();
        return session;
    }

    private ResultActions addHoliday(String asEmail, String date, String name) throws Exception {
        return mvc.perform(post("/api/admin/holidays").cookie(loginAs(asEmail)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\":\"" + date + "\",\"name\":\"" + name + "\"}"));
    }

    private ResultActions deleteHoliday(String asEmail, long id) throws Exception {
        return mvc.perform(delete("/api/admin/holidays/{id}", id).cookie(loginAs(asEmail)).with(xsrf()));
    }

    private ResultActions impact(String date) throws Exception {
        return mvc.perform(get("/api/admin/holidays/impact").param("date", date).cookie(loginAs(ADMIN)));
    }

    /** 진행 중 과정의 템플릿 할 일 (마감, 사유, 확인 필요) */
    private Map<String, Object> task(long templateId) {
        return jdbc.sql("""
                        SELECT due_date, shift_reason, needs_attention FROM task
                         WHERE course_id = :c AND template_id = :t AND status <> 'OBSOLETE'""")
                .param("c", RUNNING).param("t", templateId).query().singleRow();
    }

    private long holidayId(String date) {
        return jdbc.sql("SELECT id FROM holiday WHERE holiday_date = CAST(:d AS date)")
                .param("d", date).query(Long.class).single();
    }

    private int auditCount(String action) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :a AND target_type = 'HOLIDAY'")
                .param("a", action).query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 테스트

    @Test
    @DisplayName("미리보기: 쉬는 날이 되면 바뀌는 미완료 할 일 수 (완료·마감 지난 할 일 제외), 저장은 안 함")
    void impactPreview() throws Exception {
        impact("2026-11-20")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2026-11-20"))
                .andExpect(jsonPath("$.holiday").value(false))
                .andExpect(jsonPath("$.affectedTasks").value(1));
        // 이미 마감이 지난 날 (템플릿 2: 11-05) 과 영향 없는 날
        impact("2026-11-05").andExpect(jsonPath("$.affectedTasks").value(0));
        impact("2026-11-18").andExpect(jsonPath("$.affectedTasks").value(0));
        assertThat(task(TEMPLATE_1).get("due_date").toString()).isEqualTo("2026-11-20");
        assertThat(jdbc.sql("SELECT count(*) FROM holiday").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("추가: 201, 미완료 할 일 마감을 앞 영업일로 당기고 사유는 휴무일 이름, 완료 할 일은 그대로 (25번)")
    void addRecalculates() throws Exception {
        addHoliday(ADMIN, "2026-11-20", " 창립 기념일 ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.date").value("2026-11-20"))
                .andExpect(jsonPath("$.name").value("창립 기념일"))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.recalculatedTasks").value(1));

        Map<String, Object> moved = task(TEMPLATE_1);
        assertThat(moved.get("due_date").toString()).isEqualTo("2026-11-19");
        assertThat(moved.get("shift_reason")).isEqualTo("창립 기념일");
        Map<String, Object> done = task(TEMPLATE_3);
        assertThat(done.get("due_date").toString()).isEqualTo("2026-11-20");
        assertThat(done.get("needs_attention")).isEqualTo(false);
        assertThat(auditCount("HOLIDAY_CREATE")).isOne();

        // 목록에도 나온다
        mvc.perform(get("/api/holidays").param("year", "2026").cookie(loginAs(ADMIN)))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].name").value("창립 기념일"));
    }

    @Test
    @DisplayName("삭제: 풀리면 마감이 원래대로 돌아오고 recalculatedTasks 로 알려 준다")
    void deleteRecalculates() throws Exception {
        addHoliday(ADMIN, "2026-11-20", "창립 기념일").andExpect(status().isCreated());
        long id = holidayId("2026-11-20");
        impact("2026-11-20")
                .andExpect(jsonPath("$.holiday").value(true))
                .andExpect(jsonPath("$.affectedTasks").value(1));

        deleteHoliday(ADMIN, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.date").value("2026-11-20"))
                .andExpect(jsonPath("$.recalculatedTasks").value(1));
        Map<String, Object> back = task(TEMPLATE_1);
        assertThat(back.get("due_date").toString()).isEqualTo("2026-11-20");
        assertThat(back.get("shift_reason")).isNull();
        assertThat(auditCount("HOLIDAY_DELETE")).isOne();
    }

    @Test
    @DisplayName("이미 마감이 지난 미완료 할 일은 바꾸지 않는다")
    void pastTaskKept() throws Exception {
        addHoliday(ADMIN, "2026-11-05", "지난 휴무일")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recalculatedTasks").value(0));
        assertThat(task(TEMPLATE_2).get("due_date").toString()).isEqualTo("2026-11-05");
    }

    @Test
    @DisplayName("오류: 같은 날짜 409 HOLIDAY_DUPLICATE, 공휴일 삭제 403 HOLIDAY_READONLY, 없는 휴무일 404, 값 없음 400")
    void errors() throws Exception {
        addHoliday(ADMIN, "2026-12-25", "중복")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("HOLIDAY_DUPLICATE"));
        deleteHoliday(ADMIN, holidayId("2026-12-25"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("HOLIDAY_READONLY"));
        deleteHoliday(ADMIN, 999)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("휴무일을 찾을 수 없습니다."));
        addHoliday(ADMIN, "2026-11-20", "  ").andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/holidays").cookie(loginAs(ADMIN)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"날짜 없음\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/holidays/impact").cookie(loginAs(ADMIN)))
                .andExpect(status().isBadRequest());
        // 서버가 받는 날짜 범위 (2000-01-01 ~ 2100-12-31) 밖
        addHoliday(ADMIN, "2101-01-01", "범위 밖")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.message").value("날짜는 2000-01-01 ~ 2100-12-31 사이여야 합니다 (date: 2101-01-01)."));
        impact("1999-12-31").andExpect(status().isBadRequest());
        assertThat(auditCount("HOLIDAY_CREATE")).isZero();
    }

    @Test
    @DisplayName("공휴일 갱신: API 키가 없으면 502 HOLIDAY_SYNC_FAILED, 상태에 실패로 남고 기존 공휴일은 그대로 (API 연결은 HolidaySyncApiTest)")
    void sync() throws Exception {
        mvc.perform(get("/api/admin/holidays/sync-status").cookie(loginAs(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastRunAt").doesNotExist())
                .andExpect(jsonPath("$.result").doesNotExist())
                .andExpect(jsonPath("$.keyConfigured").value(false));

        mvc.perform(post("/api/admin/holidays/sync").cookie(loginAs(ADMIN)).with(xsrf()))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("HOLIDAY_SYNC_FAILED"))
                .andExpect(jsonPath("$.error.message").value("공휴일 API 키가 설정되지 않았습니다. 기존 목록을 유지합니다."));

        mvc.perform(get("/api/admin/holidays/sync-status").cookie(loginAs(ADMIN)))
                .andExpect(jsonPath("$.lastRunAt").isNotEmpty())
                .andExpect(jsonPath("$.result").value("FAILED"))
                .andExpect(jsonPath("$.message").value("공휴일 API 키가 설정되지 않았습니다. 기존 목록을 유지합니다."));
        assertThat(jdbc.sql("SELECT count(*) FROM holiday").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("관리자 전용: 리더는 403")
    void adminOnly() throws Exception {
        addHoliday(LEADER, "2026-11-20", "휴무").andExpect(status().isForbidden());
        deleteHoliday(LEADER, holidayId("2026-12-25")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/holidays/impact").param("date", "2026-11-20").cookie(loginAs(LEADER)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/holidays/sync").cookie(loginAs(LEADER)).with(xsrf()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/holidays/sync-status").cookie(loginAs(LEADER)))
                .andExpect(status().isForbidden());
    }
}
