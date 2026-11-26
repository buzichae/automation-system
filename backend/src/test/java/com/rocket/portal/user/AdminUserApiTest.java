package com.rocket.portal.user;

import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 가입 승인·역할 부여·사용자 수정 API (06-admin-users-master.md, 질의응답 9·12·13·29번).
 * 실제 PostgreSQL(테스트 컨테이너) + 로그인 세션 + Security 필터를 모두 거친다.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + AdminUserApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AdminUserApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";

    // 아래 setUp 의 INSERT 순서대로 ID 가 1부터 붙는다
    private static final long ADMIN = 1, LEADER = 2, ASSIGNEE = 3, WAIT_1 = 4, WAIT_2 = 5;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;

    @BeforeEach
    void setUp() {
        reset.reset();
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1), ('조직 단위 2', 2);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1), ('area2', '영역 2', 2);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('wait01@example.com', '대기 1', 'PENDING', NULL),
                    ('wait02@example.com', '대기 2', 'PENDING', NULL);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1),
                    (3, 'ASSIGNEE', NULL, NULL);
                INSERT INTO business (name) VALUES ('사업 1');
                INSERT INTO course (business_id, external_key, name, start_date, end_date, length_type, org_unit_id)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 'SHORT', 1);
                INSERT INTO course_area_manager (course_id, area_id, email, user_id) VALUES
                    (1, 1, 'wait01@example.com', NULL),
                    (1, 2, 'wait01@example.com', NULL),
                    (1, 1, 'user01@example.com', 3);
                """).update();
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

    private ResultActions approve(String asEmail, long userId, String body) throws Exception {
        return mvc.perform(post("/api/admin/users/{id}/approve", userId).cookie(loginAs(asEmail)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putRoles(String asEmail, long userId, String body) throws Exception {
        return mvc.perform(put("/api/admin/users/{id}/roles", userId).cookie(loginAs(asEmail)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String approveBody(String orgUnit, String areasJson, String rolesJson) {
        return "{\"name\":\"승인된 사람\",\"orgUnit\":\"" + orgUnit + "\",\"areas\":" + areasJson + ",\"roles\":" + rolesJson + "}";
    }

    private static final String ASSIGNEE_ROLE = "[{\"role\":\"ASSIGNEE\",\"scopeType\":null,\"scopeValue\":null}]";

    private int auditCount(String action, long targetId) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :action AND target_type = 'USER' AND target_id = :id")
                .param("action", action).param("id", targetId).query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 가입 승인

    @Nested
    @DisplayName("가입 승인 POST /api/admin/users/{id}/approve")
    class Approve {

        @Test
        @DisplayName("관리자: 다른 조직 단위로도 승인 → 활성, 소속·영역·역할 지정, 같은 이메일 담당 자리 연결(29번), 감사 로그")
        void adminApproves() throws Exception {
            approve("admin01@example.com", WAIT_1, approveBody("조직 단위 2", "[\"영역 1\"]", ASSIGNEE_ROLE))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.user.name").value("승인된 사람"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 2"))
                    .andExpect(jsonPath("$.user.areas[0]").value("영역 1"))
                    .andExpect(jsonPath("$.user.roles[0].role").value("ASSIGNEE"))
                    .andExpect(jsonPath("$.linkedCourseCount").value(2));

            assertThat(jdbc.sql("SELECT count(*) FROM course_area_manager WHERE user_id = :id")
                    .param("id", WAIT_1).query(Integer.class).single()).isEqualTo(2);
            assertThat(jdbc.sql("SELECT granted_by FROM user_role WHERE user_id = :id")
                    .param("id", WAIT_1).query(Long.class).single()).isEqualTo(ADMIN);
            assertThat(auditCount("USER_APPROVE", WAIT_1)).isEqualTo(1);
        }

        @Test
        @DisplayName("이름은 승인할 때 입력 (운영 측 답변 11/16): 앞뒤 공백 제거·감사 로그에 이전·이후, 없거나 50자 넘으면 400")
        void approveWithName() throws Exception {
            String body = approveBody("조직 단위 2", "[]", ASSIGNEE_ROLE);
            approve("admin01@example.com", WAIT_1, body.replace("\"name\":\"승인된 사람\",", ""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.fields[0].field").value("name"));
            approve("admin01@example.com", WAIT_1, body.replace("승인된 사람", "  "))
                    .andExpect(status().isBadRequest());
            approve("admin01@example.com", WAIT_1, body.replace("승인된 사람", "가".repeat(51)))
                    .andExpect(status().isBadRequest());
            String before = jdbc.sql("SELECT name FROM app_user WHERE id = :id").param("id", WAIT_1)
                    .query(String.class).single();
            assertThat(auditCount("USER_APPROVE", WAIT_1)).isZero();

            approve("admin01@example.com", WAIT_1, body.replace("승인된 사람", "  담당자 새이름 "))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.name").value("담당자 새이름"));
            String changes = jdbc.sql("SELECT changes::text FROM audit_log WHERE action = 'USER_APPROVE' AND target_id = :id")
                    .param("id", WAIT_1).query(String.class).single();
            assertThat(changes).contains("\"name\": \"" + before + "\"", "\"name\": \"담당자 새이름\"");
        }

        @Test
        @DisplayName("12번: 조직 단위 1 리더는 조직 단위 1 소속으로 담당자·조직 단위 1 리더 역할을 주며 승인할 수 있다")
        void leaderApprovesOwnOrg() throws Exception {
            approve("lead01@example.com", WAIT_2, approveBody("조직 단위 1", "[]",
                    "[{\"role\":\"ASSIGNEE\"},{\"role\":\"LEADER\",\"scopeType\":\"ORG_UNIT\",\"scopeValue\":\"조직 단위 1\"}]"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.roles.length()").value(2))
                    .andExpect(jsonPath("$.user.roles[1].scopeValue").value("조직 단위 1"))
                    .andExpect(jsonPath("$.linkedCourseCount").value(0));
        }

        @Test
        @DisplayName("12번: 리더가 다른 조직 단위 소속으로 승인하면 403 OUT_OF_SCOPE, 아무것도 바뀌지 않는다")
        void leaderOtherOrg() throws Exception {
            approve("lead01@example.com", WAIT_1, approveBody("조직 단위 2", "[]", ASSIGNEE_ROLE))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));

            assertThat(jdbc.sql("SELECT status FROM app_user WHERE id = :id").param("id", WAIT_1)
                    .query(String.class).single()).isEqualTo("PENDING");
            assertThat(auditCount("USER_APPROVE", WAIT_1)).isZero();
        }

        @Test
        @DisplayName("12번: 리더가 관리자 역할을 주면 403 ROLE_NOT_ALLOWED")
        void leaderCannotGrantAdmin() throws Exception {
            approve("lead01@example.com", WAIT_1, approveBody("조직 단위 1", "[]", "[{\"role\":\"ADMIN\",\"scopeType\":\"ALL\"}]"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ROLE_NOT_ALLOWED"));
        }

        @Test
        @DisplayName("담당자는 승인할 수 없다 (403 FORBIDDEN)")
        void assigneeForbidden() throws Exception {
            approve("user01@example.com", WAIT_1, approveBody("조직 단위 1", "[]", ASSIGNEE_ROLE))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        }

        @Test
        @DisplayName("이미 활성인 사용자는 409 USER_NOT_PENDING, 없는 사용자는 404 NOT_FOUND")
        void notPendingOrMissing() throws Exception {
            approve("admin01@example.com", ASSIGNEE, approveBody("조직 단위 1", "[]", ASSIGNEE_ROLE))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("USER_NOT_PENDING"));
            approve("admin01@example.com", 999, approveBody("조직 단위 1", "[]", ASSIGNEE_ROLE))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        }

        @Test
        @DisplayName("입력 오류는 400 VALIDATION_FAILED: 영역 2개, 없는 조직 단위, 역할 없음, 범위 형식 틀림")
        void validation() throws Exception {
            approve("admin01@example.com", WAIT_1, approveBody("조직 단위 1", "[\"영역 1\",\"영역 2\"]", ASSIGNEE_ROLE))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.fields[0].field").value("areas"));
            approve("admin01@example.com", WAIT_1, approveBody("조직 단위 9", "[]", ASSIGNEE_ROLE))
                    .andExpect(status().isBadRequest());
            approve("admin01@example.com", WAIT_1, approveBody("조직 단위 1", "[]", "[]"))
                    .andExpect(status().isBadRequest());
            approve("admin01@example.com", WAIT_1, approveBody("조직 단위 1", "[]",
                    "[{\"role\":\"LEADER\",\"scopeType\":\"ALL\"}]"))
                    .andExpect(status().isBadRequest());
            approve("admin01@example.com", WAIT_1, approveBody("조직 단위 1", "[]",
                    "[{\"role\":\"ASSIGNEE\",\"scopeType\":\"AREA\",\"scopeValue\":\"영역 1\"}]"))
                    .andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------ 사용자 미리 등록

    @Nested
    @DisplayName("사용자 미리 등록 POST /api/admin/users (운영 측 답변 11/16)")
    class Create {

        private ResultActions create(String asEmail, String body) throws Exception {
            return mvc.perform(post("/api/admin/users").cookie(loginAs(asEmail)).with(xsrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body));
        }

        private static String body(String email) {
            return "{\"email\":\"" + email + "\",\"name\":\" 새 담당자 \",\"orgUnit\":\"조직 단위 1\","
                    + "\"areas\":[\"영역 1\"],\"roles\":" + ASSIGNEE_ROLE + "}";
        }

        private long newUserId() {
            return jdbc.sql("SELECT id FROM app_user WHERE email = 'new01@example.com'").query(Long.class).single();
        }

        @Test
        @DisplayName("관리자가 등록하면 바로 활성: 처음 로그인부터 승인 대기 없이 쓰고, 같은 이메일의 빈 담당 자리는 연결")
        void createsActiveUser() throws Exception {
            jdbc.sql("INSERT INTO course_area_manager (course_id, area_id, email, user_id) VALUES (1, 2, 'new01@example.com', NULL)")
                    .update();

            create("admin01@example.com", body("  New01@Example.com "))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.user.email").value("new01@example.com"))
                    .andExpect(jsonPath("$.user.name").value("새 담당자"))
                    .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 1"))
                    .andExpect(jsonPath("$.linkedCourseCount").value(1));
            long id = newUserId();
            assertThat(auditCount("USER_CREATE", id)).isEqualTo(1);
            assertThat(jdbc.sql("SELECT count(*) FROM user_role WHERE user_id = :id AND role = 'ASSIGNEE'")
                    .param("id", id).query(Integer.class).single()).isEqualTo(1);
            assertThat(jdbc.sql("SELECT count(*) FROM course_area_manager WHERE email = 'new01@example.com' AND user_id = :id")
                    .param("id", id).query(Integer.class).single()).isEqualTo(1);

            mvc.perform(get("/api/tasks/my").cookie(loginAs("new01@example.com")))
                    .andExpect(status().isOk());   // 승인 대기라면 403
        }

        @Test
        @DisplayName("관리자만 (리더 403), 있는 이메일 409 (승인 대기는 USER_PENDING), 허용 도메인 밖 403, 형식 400")
        void rejects() throws Exception {
            create("lead01@example.com", body("new01@example.com"))
                    .andExpect(status().isForbidden());
            create("admin01@example.com", body("USER01@example.com"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("EMAIL_DUPLICATE"));
            create("admin01@example.com", body("wait01@example.com"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("USER_PENDING"));
            create("admin01@example.com", body("not-an-email"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.fields[0].field").value("email"));
            create("admin01@example.com", body("new01@example.com").replace(ASSIGNEE_ROLE, "[]"))
                    .andExpect(status().isBadRequest());
            create("admin01@example.com", body("new01@example.com").replace("조직 단위 1", "없는 조직"))
                    .andExpect(status().isBadRequest());

            jdbc.sql("UPDATE setting SET allowed_login_domains = '[\"example.com\"]'::jsonb WHERE id = 1").update();
            create("admin01@example.com", body("new01@other.example.org"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("DOMAIN_NOT_ALLOWED"));

            assertThat(jdbc.sql("SELECT count(*) FROM app_user").query(Integer.class).single()).isEqualTo(5);
            assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'USER_CREATE'")
                    .query(Integer.class).single()).isZero();
        }
    }

    // ------------------------------------------------------------------ 사용자 목록

    @Nested
    @DisplayName("사용자 목록 GET /api/admin/users")
    class ListUsers {

        @Test
        @DisplayName("관리자: 전체, ID 순, 명세서 페이지 형식 (page 는 1부터)")
        void adminSeesAll() throws Exception {
            mvc.perform(get("/api/admin/users").cookie(loginAs("admin01@example.com")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(5))
                    .andExpect(jsonPath("$.items[0].email").value("admin01@example.com"))
                    .andExpect(jsonPath("$.items[1].roles[0].scopeValue").value("조직 단위 1"))
                    .andExpect(jsonPath("$.page").value(1))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.total").value(5));
        }

        @Test
        @DisplayName("관리자: 상태·검색어(이름·이메일, 대소문자 무시)·페이지로 거르기")
        void adminFilters() throws Exception {
            Cookie admin = loginAs("admin01@example.com");
            mvc.perform(get("/api/admin/users").param("status", "PENDING").cookie(admin))
                    .andExpect(jsonPath("$.total").value(2));
            mvc.perform(get("/api/admin/users").param("q", "WAIT02").cookie(admin))
                    .andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.items[0].name").value("대기 2"));
            mvc.perform(get("/api/admin/users").param("q", "리더").cookie(admin))
                    .andExpect(jsonPath("$.items[0].email").value("lead01@example.com"));
            mvc.perform(get("/api/admin/users").param("q", "%").cookie(admin))
                    .andExpect(jsonPath("$.total").value(0));
            mvc.perform(get("/api/admin/users").param("page", "2").param("size", "2").cookie(admin))
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].email").value("user01@example.com"))
                    .andExpect(jsonPath("$.page").value(2))
                    .andExpect(jsonPath("$.total").value(5));
        }

        @Test
        @DisplayName("리더: 상태를 안 주면 승인 대기만, 다른 상태를 달라고 하면 403 FORBIDDEN")
        void leaderSeesPendingOnly() throws Exception {
            Cookie leader = loginAs("lead01@example.com");
            mvc.perform(get("/api/admin/users").cookie(leader))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.items[0].status").value("PENDING"));
            mvc.perform(get("/api/admin/users").param("status", "ACTIVE").cookie(leader))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.error.message").value("승인 대기 목록만 볼 수 있습니다."));
        }

        @Test
        @DisplayName("담당자는 403 FORBIDDEN, 잘못된 값은 400")
        void forbiddenAndInvalid() throws Exception {
            mvc.perform(get("/api/admin/users").cookie(loginAs("user01@example.com")))
                    .andExpect(status().isForbidden());
            Cookie admin = loginAs("admin01@example.com");
            mvc.perform(get("/api/admin/users").param("status", "UNKNOWN").cookie(admin))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/admin/users").param("page", "0").cookie(admin))
                    .andExpect(status().isBadRequest());
            mvc.perform(get("/api/admin/users").param("size", "101").cookie(admin))
                    .andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------ 가입 거절

    @Nested
    @DisplayName("가입 거절 POST /api/admin/users/{id}/reject")
    class Reject {

        @Test
        @DisplayName("리더: 승인 대기 → 비활성, 사유는 감사 로그에, 거절된 사람은 로그인 불가")
        void leaderRejects() throws Exception {
            mvc.perform(post("/api/admin/users/{id}/reject", WAIT_1).cookie(loginAs("lead01@example.com")).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"외부 인원\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.status").value("INACTIVE"))
                    .andExpect(jsonPath("$.user.roles").isEmpty());

            assertThat(jdbc.sql("SELECT changes ->> 'reason' FROM audit_log WHERE action = 'USER_REJECT' AND target_id = :id")
                    .param("id", WAIT_1).query(String.class).single()).isEqualTo("외부 인원");
            mvc.perform(post("/api/auth/login").with(xsrf()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"wait01@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_INACTIVE"));
        }

        @Test
        @DisplayName("거절 사유 필수: 없거나 빈칸이면 400, 상태는 그대로")
        void reasonRequired() throws Exception {
            Cookie admin = loginAs("admin01@example.com");
            mvc.perform(post("/api/admin/users/{id}/reject", WAIT_2).cookie(admin).with(xsrf()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            for (String body : new String[]{"{}", "{\"reason\":\"   \"}"}) {
                mvc.perform(post("/api/admin/users/{id}/reject", WAIT_2).cookie(admin).with(xsrf())
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                        .andExpect(jsonPath("$.error.fields[0].field").value("reason"))
                        .andExpect(jsonPath("$.error.fields[0].message").value("거절 사유를 입력해 주세요."));
            }
            assertThat(jdbc.sql("SELECT status FROM app_user WHERE id = :id").param("id", WAIT_2)
                    .query(String.class).single()).isEqualTo("PENDING");
            assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'USER_REJECT'")
                    .query(Long.class).single()).isZero();
        }

        @Test
        @DisplayName("승인 대기가 아니면 409, 담당자는 403")
        void rejectRules() throws Exception {
            Cookie admin = loginAs("admin01@example.com");
            mvc.perform(post("/api/admin/users/{id}/reject", WAIT_2).cookie(admin).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"중복 가입\"}"))
                    .andExpect(status().isOk());
            mvc.perform(post("/api/admin/users/{id}/reject", WAIT_2).cookie(admin).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"중복 가입\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("USER_NOT_PENDING"));
            mvc.perform(post("/api/admin/users/{id}/reject", WAIT_1).cookie(loginAs("user01@example.com")).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"중복 가입\"}"))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 역할 교체

    @Nested
    @DisplayName("역할·범위 변경 PUT /api/admin/users/{id}/roles")
    class ReplaceRoles {

        @Test
        @DisplayName("관리자: 역할 줄을 통째로 교체 (리더가 조직 단위·영역 범위 여러 줄), 감사 로그")
        void adminReplaces() throws Exception {
            putRoles("admin01@example.com", LEADER, """
                    {"roles":[
                      {"role":"LEADER","scopeType":"ORG_UNIT","scopeValue":"조직 단위 1"},
                      {"role":"LEADER","scopeType":"AREA","scopeValue":"영역 2"}]}""")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.roles.length()").value(2))
                    .andExpect(jsonPath("$.user.roles[0].scopeValue").value("조직 단위 1"))
                    .andExpect(jsonPath("$.user.roles[1].scopeValue").value("영역 2"));

            // 그대로 남은 줄(조직 단위 1 리더)은 시드 그대로 (지정자 없음), 새 줄만 지정자가 관리자
            assertThat(jdbc.sql("SELECT count(*) FROM user_role WHERE user_id = :id AND granted_by IS NULL")
                    .param("id", LEADER).query(Integer.class).single()).isEqualTo(1);
            assertThat(auditCount("USER_ROLES_CHANGE", LEADER)).isEqualTo(1);
        }

        @Test
        @DisplayName("마지막 관리자의 관리자 역할은 뺄 수 없다 (422 LAST_ADMIN)")
        void lastAdmin() throws Exception {
            putRoles("admin01@example.com", ADMIN, "{\"roles\":[]}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("LAST_ADMIN"));
        }

        @Test
        @DisplayName("12번: 조직 단위 1 리더는 조직 단위 1 소속 담당자에게 조직 단위 1 리더 역할을 줄 수 있다")
        void leaderPromotesOwnOrg() throws Exception {
            putRoles("lead01@example.com", ASSIGNEE, """
                    {"roles":[{"role":"ASSIGNEE"},{"role":"LEADER","scopeType":"ORG_UNIT","scopeValue":"조직 단위 1"}]}""")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.roles.length()").value(2));
        }

        @Test
        @DisplayName("리더는 관리자(소속 없음)의 역할을 바꿀 수 없다 (403 OUT_OF_SCOPE)")
        void leaderCannotTouchAdmin() throws Exception {
            putRoles("lead01@example.com", ADMIN, "{\"roles\":[]}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));
        }

        @Test
        @DisplayName("바뀐 것이 없으면 감사 로그를 남기지 않는다")
        void noChangeNoAudit() throws Exception {
            putRoles("admin01@example.com", ASSIGNEE, "{\"roles\":[{\"role\":\"ASSIGNEE\"}]}")
                    .andExpect(status().isOk());
            assertThat(auditCount("USER_ROLES_CHANGE", ASSIGNEE)).isZero();
        }

        @Test
        @DisplayName("CSRF 토큰이 없으면 403")
        void csrfRequired() throws Exception {
            mvc.perform(put("/api/admin/users/{id}/roles", ASSIGNEE).cookie(loginAs("admin01@example.com"))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[]}"))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 사용자 수정

    private ResultActions patchUser(String asEmail, long userId, String body) throws Exception {
        return mvc.perform(patch("/api/admin/users/{id}", userId).cookie(loginAs(asEmail)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Nested
    @DisplayName("사용자 수정 PATCH /api/admin/users/{id}")
    class Update {

        @Test
        @DisplayName("관리자: 이름·소속·영역을 바꾸고 { user } 로 돌려준다, 감사 로그 USER_UPDATE")
        void updatesProfile() throws Exception {
            patchUser("admin01@example.com", ASSIGNEE,
                    "{\"name\":\" 담당자 하나 \",\"orgUnit\":\"조직 단위 2\",\"areas\":[\"영역 2\"]}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.id").value(ASSIGNEE))
                    .andExpect(jsonPath("$.user.name").value("담당자 하나"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 2"))
                    .andExpect(jsonPath("$.user.areas[0]").value("영역 2"))
                    .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.user.roles[0].role").value("ASSIGNEE"));
            assertThat(auditCount("USER_UPDATE", ASSIGNEE)).isOne();
        }

        @Test
        @DisplayName("보내지 않은 필드는 그대로, 빈 영역 배열이면 영역 없음")
        void partial() throws Exception {
            patchUser("admin01@example.com", ASSIGNEE, "{\"areas\":[\"영역 1\"]}").andExpect(status().isOk());
            patchUser("admin01@example.com", ASSIGNEE, "{\"areas\":[]}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.name").value("담당자 1"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 1"))
                    .andExpect(jsonPath("$.user.areas.length()").value(0));
        }

        @Test
        @DisplayName("비활성으로 바꾸면 그 사람의 로그인 세션은 다음 요청부터 403 ACCOUNT_INACTIVE (41번)")
        void deactivate() throws Exception {
            Cookie userSession = loginAs("user01@example.com");
            patchUser("admin01@example.com", ASSIGNEE, "{\"status\":\"INACTIVE\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.status").value("INACTIVE"));
            mvc.perform(get("/api/me").cookie(userSession))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_INACTIVE"));
            // 다시 활성으로
            patchUser("admin01@example.com", ASSIGNEE, "{\"status\":\"ACTIVE\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.status").value("ACTIVE"));
        }

        @Test
        @DisplayName("마지막 활성 관리자는 비활성화할 수 없다: 422 LAST_ADMIN")
        void lastAdmin() throws Exception {
            patchUser("admin01@example.com", ADMIN, "{\"status\":\"INACTIVE\"}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("LAST_ADMIN"))
                    .andExpect(jsonPath("$.error.message").value("마지막 관리자는 비활성화할 수 없습니다."));
            // 다른 활성 관리자가 있으면 가능
            jdbc.sql("UPDATE user_role SET role = 'ADMIN', scope_type = 'ALL', scope_value = NULL WHERE user_id = 2")
                    .update();
            patchUser("admin01@example.com", ADMIN, "{\"status\":\"INACTIVE\"}")
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("승인 대기 사용자는 수정하지 않는다: 409 USER_PENDING")
        void pending() throws Exception {
            patchUser("admin01@example.com", WAIT_1, "{\"name\":\"대기 하나\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("USER_PENDING"));
        }

        @Test
        @DisplayName("거절로 비활성이 된 사람(소속 없음)을 켤 때는 소속 조직 단위가 필요하다")
        void reactivateNeedsOrgUnit() throws Exception {
            jdbc.sql("UPDATE app_user SET status = 'INACTIVE' WHERE id = :id").param("id", WAIT_2).update();
            patchUser("admin01@example.com", WAIT_2, "{\"status\":\"ACTIVE\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            patchUser("admin01@example.com", WAIT_2, "{\"status\":\"ACTIVE\",\"orgUnit\":\"조직 단위 1\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 1"));
        }

        @Test
        @DisplayName("값 오류는 400: 없는 조직 단위, 상태 PENDING, 영역 두 개, 빈 이름")
        void invalid() throws Exception {
            patchUser("admin01@example.com", ASSIGNEE, "{\"orgUnit\":\"없는 조직\"}")
                    .andExpect(status().isBadRequest());
            patchUser("admin01@example.com", ASSIGNEE, "{\"status\":\"PENDING\"}")
                    .andExpect(status().isBadRequest());
            patchUser("admin01@example.com", ASSIGNEE, "{\"areas\":[\"영역 1\",\"영역 2\"]}")
                    .andExpect(status().isBadRequest());
            patchUser("admin01@example.com", ASSIGNEE, "{\"name\":\"  \"}")
                    .andExpect(status().isBadRequest());
            assertThat(auditCount("USER_UPDATE", ASSIGNEE)).isZero();
        }

        @Test
        @DisplayName("관리자 전용: 리더는 403, 없는 사용자는 404")
        void permissions() throws Exception {
            patchUser("lead01@example.com", ASSIGNEE, "{\"name\":\"바꿈\"}")
                    .andExpect(status().isForbidden());
            patchUser("admin01@example.com", 999, "{\"name\":\"바꿈\"}")
                    .andExpect(status().isNotFound());
        }
    }
}
