package com.rocket.portal.admin;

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
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 감사 로그 조회 GET /api/admin/audit (08-admin-system.md, 기능 F19).
 * <pre>
 * 기록 (시각은 KST)                              동작                대상
 * 1  11-08 10:00  관리자 1   COURSE_CREATE       과정 1 (C-1)
 * 2  11-09 09:00  리더 1     USER_APPROVE        담당자 1
 * 3  11-09 23:30  담당자 1   TASK_COMPLETE       과정 1 의 할 일 T1
 * 4  11-10 00:10  관리자 1   COURSE_DELETE       지워진 과정 (기록의 externalKey·name 으로)
 * 5  11-10 08:00  관리자 1   COURSE_IMPORT       가져오기 작업 (파일 이름·건수)
 * 6  11-10 09:00  (사람 없음) MASTER_UPDATE      조직 단위 1
 * </pre>
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + AdminAuditApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AdminAuditApiTest.ClockOverride.class})
class AdminAuditApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-10T03:00:00Z");
    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com",
            ASSIGNEE = "user01@example.com";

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
                    (1, 'ADMIN', 'ALL', NULL), (2, 'LEADER', 'ORG_UNIT', 1), (3, 'ASSIGNEE', NULL, NULL);
                INSERT INTO business (name) VALUES ('사업 1');
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, base_date_type, sort_order)
                    VALUES (1, 'T1', '할 일 T1', '준비', 1, 'START_DATE', 1);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days)
                    VALUES (1, 'DEFAULT', '', 7);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 20, 'SHORT', 1);
                """).update();
        taskGeneration.generateForNewCourse(1L);
        long taskId = jdbc.sql("SELECT id FROM task WHERE course_id = 1 AND template_id = 1")
                .query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO audit_log (action, target_type, target_id, actor_id, acted_at, changes) VALUES
                          ('COURSE_CREATE', 'COURSE', 1, 1, '2026-11-08T10:00:00+09:00', '{"externalKey":"C-1","createdTasks":1}'),
                          ('USER_APPROVE', 'USER', 3, 2, '2026-11-09T09:00:00+09:00', '{"before":{"status":"PENDING"}}'),
                          ('TASK_COMPLETE', 'TASK', :taskId, 3, '2026-11-09T23:30:00+09:00', '{"actorRole":"ASSIGNEE"}'),
                          ('COURSE_DELETE', 'COURSE', 99, 1, '2026-11-10T00:10:00+09:00',
                           '{"externalKey":"C-GONE","name":"지운 과정","result":"DELETED"}'),
                          ('COURSE_IMPORT', 'IMPORT_JOB', 7, 1, '2026-11-10T08:00:00+09:00',
                           '{"fileName":"courses.csv","added":1,"changed":2}'),
                          ('MASTER_UPDATE', 'ORG_UNIT', 1, NULL, '2026-11-10T09:00:00+09:00', NULL)""")
                .param("taskId", taskId).update();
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

    private ResultActions audit(String as, String... params) throws Exception {
        var request = get("/api/admin/audit").cookie(loginAs(as));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    // ------------------------------------------------------------------ 테스트

    @Test
    @DisplayName("기본: 최신순, 처리한 사람, 대상 유형별 detail(지워진 과정은 기록 값), 시각은 KST, changes 그대로")
    void list() throws Exception {
        audit(ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.items[*].action", contains("MASTER_UPDATE", "COURSE_IMPORT", "COURSE_DELETE",
                        "TASK_COMPLETE", "USER_APPROVE", "COURSE_CREATE")))
                .andExpect(jsonPath("$.items[*].detail", contains("조직 단위 1", "courses.csv · 추가 1 · 변경 2",
                        "C-GONE 지운 과정", "과정 1 · 할 일 T1", "담당자 1 (user01@example.com)", "C-1 과정 1")))
                .andExpect(jsonPath("$.items[0].actor").value(nullValue()))
                .andExpect(jsonPath("$.items[0].changes").value(nullValue()))
                .andExpect(jsonPath("$.items[1].at").value("2026-11-10T08:00:00+09:00"))
                .andExpect(jsonPath("$.items[1].actor.email").value(ADMIN))
                .andExpect(jsonPath("$.items[1].actor.name").value("관리자 1"))
                .andExpect(jsonPath("$.items[1].targetType").value("IMPORT_JOB"))
                .andExpect(jsonPath("$.items[1].targetId").value(7))
                .andExpect(jsonPath("$.items[1].changes.added").value(1))
                .andExpect(jsonPath("$.items[2].changes.result").value("DELETED"));
    }

    @Test
    @DisplayName("거르기: 날짜는 KST 하루 단위 양 끝 포함, 사용자 이메일(대소문자 무시), 동작. 함께 쓰면 모두 만족")
    void filters() throws Exception {
        // 11-09 23:30 은 9일, 11-10 00:10 은 10일
        audit(ADMIN, "from", "2026-11-09", "to", "2026-11-09")
                .andExpect(jsonPath("$.items[*].action", contains("TASK_COMPLETE", "USER_APPROVE")));
        audit(ADMIN, "from", "2026-11-10")
                .andExpect(jsonPath("$.total").value(3));
        audit(ADMIN, "to", "2026-11-08")
                .andExpect(jsonPath("$.items[*].action", contains("COURSE_CREATE")));
        audit(ADMIN, "user", "LEAD01@example.com")
                .andExpect(jsonPath("$.items[*].action", contains("USER_APPROVE")));
        audit(ADMIN, "action", "task_complete")
                .andExpect(jsonPath("$.items[*].detail", contains("과정 1 · 할 일 T1")));
        audit(ADMIN, "user", ADMIN, "action", "COURSE_CREATE", "from", "2026-11-09")
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.items", empty()));
        audit(ADMIN, "user", "nobody@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName("페이지: size·page 대로 자르고 total 은 전체")
    void paging() throws Exception {
        audit(ADMIN, "page", "2", "size", "4")
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.items[*].action", contains("USER_APPROVE", "COURSE_CREATE")));
    }

    @Test
    @DisplayName("400: 모르는 동작, from 이 to 보다 늦음, 날짜 형식, page·size 범위")
    void errors() throws Exception {
        for (String[] params : List.of(
                new String[]{"action", "NOT_AN_ACTION"},
                new String[]{"from", "2026-11-10", "to", "2026-11-09"},
                new String[]{"from", "2026/11/10"},
                new String[]{"page", "0"},
                new String[]{"size", "0"},
                new String[]{"size", "101"})) {
            audit(ADMIN, params)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    @DisplayName("관리자만: 리더·담당자는 403")
    void adminOnly() throws Exception {
        audit(LEADER).andExpect(status().isForbidden());
        audit(ASSIGNEE).andExpect(status().isForbidden());
    }
}
