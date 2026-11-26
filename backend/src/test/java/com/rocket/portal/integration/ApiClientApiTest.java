package com.rocket.portal.integration;

import com.jayway.jsonpath.JsonPath;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.rocket.portal.task.service.TaskGenerationService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 서비스 토큰·연동 API (08-admin-system.md, 기능 F25, 공통 테스트 P04·P05).
 * 오늘은 2026-11-09(월) KST, 공휴일 없음.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + ApiClientApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ApiClientApiTest.ClockOverride.class})
class ApiClientApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");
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
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1),
                    (3, 'ASSIGNEE', NULL, NULL);
                INSERT INTO business (name, sort_order) VALUES ('사업 1', 1), ('사업 2', 2);
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, base_date_type,
                                           requires_leader_check, sort_order) VALUES
                    (1, 'T1', '할 일 T1', '준비', 1, 'START_DATE', false, 1),
                    (1, 'T2', '할 일 T2', '운영', 1, 'END_DATE', false, 2),
                    (1, 'T3', '할 일 T3', '준비', 1, 'START_DATE', false, 3),
                    (1, 'T4', '할 일 T4', '준비', 1, 'START_DATE', true, 4),
                    (1, 'T5', '할 일 T5', '운영', 1, 'ALWAYS', false, 5),
                    (2, 'B1', '할 일 B1', '종료', 1, 'END_DATE', false, 1);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days) VALUES
                    (1, 'DEFAULT', '', 7), (2, 'DEFAULT', '', 1), (3, 'DEFAULT', '', -10), (4, 'DEFAULT', '', 0),
                    (6, 'DEFAULT', '', 1);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id, deleted_at)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 20, 'SHORT', 1, NULL),
                           (2, 'C-2', '과정 2', '2026-11-02', '2026-11-30', 20, 'SHORT', 1, NULL),
                           (1, 'C-OLD', '보관된 과정', '2026-01-05', '2026-03-31', 20, 'SHORT', 1, now()),
                           (1, 'C-PAST', '끝난 과정', '2026-09-01', '2026-10-30', 20, 'SHORT', 1, NULL);
                """).update();
        taskGeneration.generateForNewCourse(1);
        taskGeneration.generateForNewCourse(2);
        // C-1: T4(리더 확인 필요) 완료 → 확인 대기
        jdbc.sql("""
                UPDATE task SET status = 'DONE', completed_by = 3, completed_at = '2026-11-03T10:00:00+09:00'
                 WHERE course_id = 1 AND template_id = 4;
                INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at, memo)
                    SELECT id, 'COMPLETE', 3, 'ASSIGNEE', '2026-11-03T10:00:00+09:00', '메모'
                      FROM task WHERE course_id = 1 AND template_id = 4;
                """).update();
    }

    // ------------------------------------------------------------------ 도우미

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
        return mvc.perform(post("/api/auth/login").with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
    }

    private ResultActions issue(String as, String body) throws Exception {
        return mvc.perform(post("/api/admin/api-clients").cookie(loginAs(as)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** 발급하고 원문 토큰을 돌려준다 */
    private String issueToken(String body) throws Exception {
        String res = issue(ADMIN, body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.token");
    }

    private ResultActions callWith(String token, String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer " + token));
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 관리

    @Nested
    @DisplayName("토큰 관리 /api/admin/api-clients")
    class Manage {

        @Test
        @DisplayName("발급: 201, 원문은 응답에서 한 번만, DB 에는 해시·앞자리만, 감사 로그")
        void issueOnce() throws Exception {
            String body = issue(ADMIN, "{\"name\":\" 현황판 연동 \",\"scope\":\"READ\",\"businesses\":[\"사업 2\",\"사업 1\",\"사업 2\"]}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.name").value("현황판 연동"))
                    .andExpect(jsonPath("$.scope").value("READ"))
                    .andExpect(jsonPath("$.businesses", contains("사업 1", "사업 2")))
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.lastUsedAt").value(nullValue()))
                    .andExpect(jsonPath("$.createdAt").value(startsWith("2026-11-09T09:00:00+09:00")))
                    .andExpect(jsonPath("$.token", startsWith("axk_")))
                    .andReturn().getResponse().getContentAsString();
            String token = JsonPath.read(body, "$.token");
            String hash = jdbc.sql("SELECT token_hash FROM api_client").query(String.class).single();
            assertThat(hash).hasSize(64).isNotEqualTo(token);
            assertThat(jdbc.sql("SELECT token_prefix FROM api_client").query(String.class).single())
                    .isEqualTo(token.substring(0, 12));
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'API_CLIENT_ISSUE'")).isEqualTo(1);
            assertThat(jdbc.sql("SELECT changes::text FROM audit_log").query(String.class).single()).doesNotContain(token);

            mvc.perform(get("/api/admin/audit").param("action", "API_CLIENT_ISSUE").cookie(loginAs(ADMIN)))
                    .andExpect(jsonPath("$.items[0].detail").value("현황판 연동"));
        }

        @Test
        @DisplayName("발급 검사: 이름 없음·모르는 권한·없는 사업 400, 리더 403")
        void issueRejects() throws Exception {
            issue(ADMIN, "{\"name\":\" \",\"scope\":\"READ\"}").andExpect(status().isBadRequest());
            issue(ADMIN, "{\"name\":\"연동\",\"scope\":\"ALL\"}").andExpect(status().isBadRequest());
            issue(ADMIN, "{\"name\":\"연동\",\"scope\":\"READ\",\"businesses\":[\"사업 9\"]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message").value("사업 「사업 9」을(를) 찾을 수 없습니다."));
            issue(LEADER, "{\"name\":\"연동\",\"scope\":\"READ\"}").andExpect(status().isForbidden());
            assertThat(count("SELECT count(*) FROM api_client")).isZero();
        }

        @Test
        @DisplayName("목록·폐기: 원문 없음, 폐기하면 REVOKED 로 남음, 다시 폐기해도 204, 없는 ID 404")
        void listAndRevoke() throws Exception {
            issueToken("{\"name\":\"연동 1\",\"scope\":\"READ\"}");
            clock.set(TODAY.plusSeconds(60));
            String second = issue(ADMIN, "{\"name\":\"연동 2\",\"scope\":\"WRITE\"}")
                    .andReturn().getResponse().getContentAsString();
            long id = ((Number) JsonPath.read(second, "$.id")).longValue();

            mvc.perform(get("/api/admin/api-clients").cookie(loginAs(ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.items[0].name").value("연동 2"))
                    .andExpect(jsonPath("$.items[0].businesses", empty()))
                    .andExpect(jsonPath("$.items[0].token").doesNotExist());

            Cookie admin = loginAs(ADMIN);
            mvc.perform(delete("/api/admin/api-clients/{id}", id).cookie(admin).with(xsrf()))
                    .andExpect(status().isNoContent());
            mvc.perform(delete("/api/admin/api-clients/{id}", id).cookie(admin).with(xsrf()))
                    .andExpect(status().isNoContent());
            mvc.perform(delete("/api/admin/api-clients/{id}", 999).cookie(admin).with(xsrf()))
                    .andExpect(status().isNotFound());
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'API_CLIENT_REVOKE'")).isEqualTo(1);

            mvc.perform(get("/api/admin/api-clients").cookie(admin))
                    .andExpect(jsonPath("$.items[0].status").value("REVOKED"))
                    .andExpect(jsonPath("$.items[1].status").value("ACTIVE"));
            mvc.perform(get("/api/admin/api-clients").cookie(loginAs(LEADER))).andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 연동 API

    @Nested
    @DisplayName("연동 API /api/integration")
    class Integration {

        @Test
        @DisplayName("과정 요약: 상시 업무 제외 건수, 다음 마감, 마지막 처리 시각, 사람 이름·메모 없음")
        void summary() throws Exception {
            String token = issueToken("{\"name\":\"연동\",\"scope\":\"READ\"}");
            String body = callWith(token, "/api/integration/courses/C-1/summary")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.externalKey").value("C-1"))
                    .andExpect(jsonPath("$.total").value(4))
                    .andExpect(jsonPath("$.done").value(1))
                    .andExpect(jsonPath("$.overdue").value(1))
                    .andExpect(jsonPath("$.dueSoon").value(1))
                    .andExpect(jsonPath("$.awaitingReview").value(1))
                    .andExpect(jsonPath("$.nextDue.title").value("할 일 T1"))
                    .andExpect(jsonPath("$.nextDue.dueDate").value("2026-11-09"))
                    .andExpect(jsonPath("$.nextDue.rawDate").value("2026-11-09"))
                    .andExpect(jsonPath("$.nextDue.shiftReason").value(nullValue()))
                    .andExpect(jsonPath("$.lastActivityAt").value("2026-11-03T10:00:00+09:00"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("담당자").doesNotContain("메모");
            assertThat(jdbc.sql("SELECT last_used_at IS NOT NULL FROM api_client").query(Boolean.class).single()).isTrue();

            callWith(token, "/api/integration/courses/C-2/summary")
                    .andExpect(jsonPath("$.lastActivityAt").value(nullValue()));
            callWith(token, "/api/integration/courses/C-OLD/summary").andExpect(status().isNotFound());
            callWith(token, "/api/integration/courses/NOPE/summary").andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("여러 과정 요약: 보관 제외, from 은 그날 이후 끝나는 과정, business 거르기")
        void list() throws Exception {
            String token = issueToken("{\"name\":\"연동\",\"scope\":\"READ\"}");
            callWith(token, "/api/integration/courses/summary")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].externalKey", contains("C-PAST", "C-1", "C-2")));
            callWith(token, "/api/integration/courses/summary?from=2026-11-09")
                    .andExpect(jsonPath("$.items[*].externalKey", contains("C-1", "C-2")));
            callWith(token, "/api/integration/courses/summary?business=사업 2")
                    .andExpect(jsonPath("$.items[*].externalKey", contains("C-2")))
                    .andExpect(jsonPath("$.items[0].total").value(1));
            callWith(token, "/api/integration/courses/summary?from=2026-13-01").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("허용 사업만: 다른 사업 과정은 404, 목록에서 빠짐")
        void businessScope() throws Exception {
            String token = issueToken("{\"name\":\"연동\",\"scope\":\"READ\",\"businesses\":[\"사업 2\"]}");
            callWith(token, "/api/integration/courses/C-2/summary").andExpect(status().isOk());
            callWith(token, "/api/integration/courses/C-1/summary").andExpect(status().isNotFound());
            callWith(token, "/api/integration/courses/summary")
                    .andExpect(jsonPath("$.items[*].externalKey", contains("C-2")));
            callWith(token, "/api/integration/courses/summary?business=사업 1")
                    .andExpect(jsonPath("$.items", empty()));
        }

        @Test
        @DisplayName("P04 토큰 없음·틀림·폐기 → 401 INVALID_TOKEN")
        void p04InvalidToken() throws Exception {
            mvc.perform(get("/api/integration/courses/summary"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("INVALID_TOKEN"));
            callWith("axk_wrong", "/api/integration/courses/summary")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("INVALID_TOKEN"));

            String body = issue(ADMIN, "{\"name\":\"연동\",\"scope\":\"READ\"}").andReturn().getResponse().getContentAsString();
            String token = JsonPath.read(body, "$.token");
            long id = ((Number) JsonPath.read(body, "$.id")).longValue();
            callWith(token, "/api/integration/courses/summary").andExpect(status().isOk());
            mvc.perform(delete("/api/admin/api-clients/{id}", id).cookie(loginAs(ADMIN)).with(xsrf()))
                    .andExpect(status().isNoContent());
            callWith(token, "/api/integration/courses/summary")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("INVALID_TOKEN"));
        }

        @Test
        @DisplayName("P05 토큰으로 일반 API 거부, 사람 세션으로 연동 API 거부")
        void p05Separation() throws Exception {
            String token = issueToken("{\"name\":\"연동\",\"scope\":\"WRITE\"}");
            long taskId = jdbc.sql("SELECT id FROM task WHERE course_id = 1 AND template_id = 1").query(Long.class).single();
            mvc.perform(post("/api/tasks/{id}/complete", taskId).header("Authorization", "Bearer " + token).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
            callWith(token, "/api/me").andExpect(status().isUnauthorized());
            assertThat(count("SELECT count(*) FROM task WHERE status = 'DONE'")).isEqualTo(1);

            mvc.perform(get("/api/integration/courses/summary").cookie(loginAs(ADMIN)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("INVALID_TOKEN"));
        }
    }

    // ------------------------------------------------------------------ 호출 기록

    @Test
    @DisplayName("호출 기록: 성공·실패 모두 남고 최신순, clientId·날짜로 거르기")
    void logs() throws Exception {
        String body = issue(ADMIN, "{\"name\":\"현황판 연동\",\"scope\":\"READ\"}").andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.token");
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        callWith(token, "/api/integration/courses/C-1/summary").andExpect(status().isOk());
        clock.set(TODAY.plusSeconds(60));
        callWith(token, "/api/integration/courses/NOPE/summary").andExpect(status().isNotFound());
        clock.set(TODAY.plusSeconds(120));
        callWith("axk_wrong", "/api/integration/courses/summary").andExpect(status().isUnauthorized());

        Cookie admin = loginAs(ADMIN);
        mvc.perform(get("/api/admin/api-clients/logs").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].statusCode").value(401))
                .andExpect(jsonPath("$.items[0].clientName").value(nullValue()))
                .andExpect(jsonPath("$.items[1].statusCode").value(404))
                .andExpect(jsonPath("$.items[2].clientName").value("현황판 연동"))
                .andExpect(jsonPath("$.items[2].method").value("GET"))
                .andExpect(jsonPath("$.items[2].path").value("/api/integration/courses/C-1/summary"))
                .andExpect(jsonPath("$.items[2].statusCode").value(200))
                .andExpect(jsonPath("$.items[2].at").value("2026-11-09T09:00:00+09:00"));
        mvc.perform(get("/api/admin/api-clients/logs").param("clientId", String.valueOf(id)).cookie(admin))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[*].statusCode", hasItem(200)));
        mvc.perform(get("/api/admin/api-clients/logs").param("from", "2026-11-10").cookie(admin))
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/api-clients/logs").param("from", "2026-11-10").param("to", "2026-11-09").cookie(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/api-clients/logs").cookie(loginAs(LEADER))).andExpect(status().isForbidden());
    }
}
