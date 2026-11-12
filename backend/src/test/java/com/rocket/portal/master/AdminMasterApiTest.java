package com.rocket.portal.master;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 기준 정보 등록·수정 POST·PATCH /api/admin/businesses · areas · org-units (06-admin-users-master.md).
 * 실제 PostgreSQL(테스트 컨테이너) + 로그인 세션 + Security 필터를 모두 거친다.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + AdminMasterApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AdminMasterApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";

    private static final String ADMIN = "admin01@example.com";
    private static final String LEADER = "lead01@example.com";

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
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1), ('조직 단위 2', 5);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1), ('area2', '영역 2', 2);
                INSERT INTO business (name, sort_order) VALUES ('사업 1', 1), ('사업 2', 2);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, length_type, org_unit_id)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 'SHORT', 1);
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

    private ResultActions create(String asEmail, String path, String body) throws Exception {
        return mvc.perform(post("/api/admin/" + path).cookie(loginAs(asEmail)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions update(String asEmail, String path, long id, String body) throws Exception {
        return mvc.perform(patch("/api/admin/" + path + "/{id}", id).cookie(loginAs(asEmail)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int auditCount(String action, String targetType) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :action AND target_type = :type")
                .param("action", action).param("type", targetType).query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 사업

    @Nested
    @DisplayName("사업 POST·PATCH /api/admin/businesses")
    class Businesses {

        @Test
        @DisplayName("등록: 201, 순서를 안 주면 맨 뒤, 사용 여부 기본 true, 감사 로그 MASTER_CREATE")
        void create() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "businesses", "{\"name\":\" 사업 3 \"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").isNumber())
                    .andExpect(jsonPath("$.name").value("사업 3"))
                    .andExpect(jsonPath("$.order").value(3))
                    .andExpect(jsonPath("$.active").value(true));
            assertThat(auditCount("MASTER_CREATE", "BUSINESS")).isOne();
            mvc.perform(get("/api/businesses").cookie(loginAs(ADMIN)))
                    .andExpect(jsonPath("$.items.length()").value(3))
                    .andExpect(jsonPath("$.items[2].name").value("사업 3"));
        }

        @Test
        @DisplayName("등록: 순서·사용 여부를 주면 그대로")
        void createWithValues() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "businesses", "{\"name\":\"사업 0\",\"order\":0,\"active\":false}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.order").value(0))
                    .andExpect(jsonPath("$.active").value(false));
        }

        @Test
        @DisplayName("수정: 이름을 바꿔도 과정은 ID 로 이어져 있어 새 이름으로 보인다, 감사 로그는 바뀐 항목만")
        void rename() throws Exception {
            update(ADMIN, "businesses", 1, "{\"name\":\"사업 하나\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("사업 하나"))
                    .andExpect(jsonPath("$.order").value(1))
                    .andExpect(jsonPath("$.active").value(true));
            mvc.perform(get("/api/courses/{id}", 1).cookie(loginAs(ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.business").value("사업 하나"));
            String changes = jdbc.sql("SELECT changes::text FROM audit_log WHERE action = 'MASTER_UPDATE'")
                    .query(String.class).single();
            assertThat(changes).contains("사업 하나").doesNotContain("order");
        }

        @Test
        @DisplayName("수정: active=false 로 끈다 (삭제 대신). 같은 값으로 저장하면 감사 로그 없음")
        void deactivate() throws Exception {
            update(ADMIN, "businesses", 2, "{\"active\":false}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false));
            update(ADMIN, "businesses", 2, "{\"active\":false}").andExpect(status().isOk());
            assertThat(auditCount("MASTER_UPDATE", "BUSINESS")).isOne();
        }

        @Test
        @DisplayName("이름이 겹치면 409 NAME_DUPLICATE (자기 이름 그대로는 허용)")
        void duplicate() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "businesses", "{\"name\":\"사업 1\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("NAME_DUPLICATE"));
            update(ADMIN, "businesses", 2, "{\"name\":\"사업 1\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("NAME_DUPLICATE"));
            update(ADMIN, "businesses", 1, "{\"name\":\"사업 1\"}").andExpect(status().isOk());
        }

        @Test
        @DisplayName("값 오류 400 (이름 없음·빈 이름·101자·음수 순서), 없는 사업 404")
        void invalid() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "businesses", "{\"order\":1}").andExpect(status().isBadRequest());
            AdminMasterApiTest.this.create(ADMIN, "businesses", "{\"name\":\"  \"}").andExpect(status().isBadRequest());
            AdminMasterApiTest.this.create(ADMIN, "businesses", "{\"name\":\"" + "가".repeat(101) + "\"}")
                    .andExpect(status().isBadRequest());
            update(ADMIN, "businesses", 1, "{\"order\":-1}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            update(ADMIN, "businesses", 999, "{\"name\":\"없음\"}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.message").value("사업을 찾을 수 없습니다."));
        }
    }

    // ------------------------------------------------------------------ 영역

    @Nested
    @DisplayName("영역 POST·PATCH /api/admin/areas")
    class Areas {

        @Test
        @DisplayName("등록: 201, 열람·대리 기본 false, 새 영역이 가져오기 양식 열(assignee_<code>)에 바로 생긴다")
        void create() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "areas", "{\"code\":\"area9\",\"name\":\"영역 9\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.code").value("area9"))
                    .andExpect(jsonPath("$.name").value("영역 9"))
                    .andExpect(jsonPath("$.order").value(3))
                    .andExpect(jsonPath("$.canViewOtherAreas").value(false))
                    .andExpect(jsonPath("$.delegationEnabled").value(false))
                    .andExpect(jsonPath("$.active").value(true));
            assertThat(auditCount("MASTER_CREATE", "AREA")).isOne();
            mvc.perform(get("/api/admin/courses/import/template.csv").cookie(loginAs(ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("assignee_area9")));
        }

        @Test
        @DisplayName("코드 형식: 영문 소문자로 시작, 소문자·숫자·밑줄 30자 이하. 아니면 400")
        void codeFormat() throws Exception {
            for (String code : new String[]{"", "Area3", "3area", "area-3", "영역", "a".repeat(31)}) {
                AdminMasterApiTest.this.create(ADMIN, "areas", "{\"code\":\"" + code + "\",\"name\":\"영역 X\"}")
                        .andExpect(status().isBadRequest());
            }
            AdminMasterApiTest.this.create(ADMIN, "areas", "{\"code\":\"area_3\",\"name\":\"영역 3\"}")
                    .andExpect(status().isCreated());
        }

        @Test
        @DisplayName("코드가 겹치면 409 CODE_DUPLICATE, 이름이 겹치면 409 NAME_DUPLICATE")
        void duplicate() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "areas", "{\"code\":\"area1\",\"name\":\"새 영역\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("CODE_DUPLICATE"));
            AdminMasterApiTest.this.create(ADMIN, "areas", "{\"code\":\"area3\",\"name\":\"영역 1\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("NAME_DUPLICATE"));
            AdminMasterApiTest.this.update(ADMIN, "areas", 2, "{\"name\":\"영역 1\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("NAME_DUPLICATE"));
        }

        @Test
        @DisplayName("수정: 이름·순서·열람·대리·사용 여부. 코드는 바꿀 수 없다(같은 값은 허용)")
        void update() throws Exception {
            AdminMasterApiTest.this.update(ADMIN, "areas", 1,
                            "{\"code\":\"area1\",\"name\":\"영역 하나\",\"order\":7,\"canViewOtherAreas\":true,"
                                    + "\"delegationEnabled\":true,\"active\":false}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("area1"))
                    .andExpect(jsonPath("$.name").value("영역 하나"))
                    .andExpect(jsonPath("$.order").value(7))
                    .andExpect(jsonPath("$.canViewOtherAreas").value(true))
                    .andExpect(jsonPath("$.delegationEnabled").value(true))
                    .andExpect(jsonPath("$.active").value(false));
            AdminMasterApiTest.this.update(ADMIN, "areas", 1, "{\"code\":\"area7\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message").value("영역 코드는 바꿀 수 없습니다."));
            AdminMasterApiTest.this.update(ADMIN, "areas", 999, "{\"name\":\"없음\"}")
                    .andExpect(status().isNotFound());
        }
    }

    // ------------------------------------------------------------------ 조직 단위

    @Nested
    @DisplayName("조직 단위 POST·PATCH /api/admin/org-units")
    class OrgUnits {

        @Test
        @DisplayName("등록: 201, 순서는 맨 뒤, 전체 공개 기본 false")
        void create() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "org-units", "{\"name\":\"조직 단위 3\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.name").value("조직 단위 3"))
                    .andExpect(jsonPath("$.order").value(6))
                    .andExpect(jsonPath("$.active").value(true))
                    .andExpect(jsonPath("$.isPublic").value(false));
            assertThat(auditCount("MASTER_CREATE", "ORG_UNIT")).isOne();
        }

        @Test
        @DisplayName("수정: 전체 공개(폐쇄된 조직)로 바꾸고 끈다")
        void update() throws Exception {
            AdminMasterApiTest.this.update(ADMIN, "org-units", 2, "{\"isPublic\":true,\"active\":false}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.isPublic").value(true))
                    .andExpect(jsonPath("$.active").value(false))
                    .andExpect(jsonPath("$.name").value("조직 단위 2"));
            mvc.perform(get("/api/org-units").cookie(loginAs(ADMIN)))
                    .andExpect(jsonPath("$.items[1].isPublic").value(true));
        }

        @Test
        @DisplayName("이름이 겹치면 409, 없는 조직 단위 404")
        void errors() throws Exception {
            AdminMasterApiTest.this.create(ADMIN, "org-units", "{\"name\":\"조직 단위 1\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("NAME_DUPLICATE"));
            AdminMasterApiTest.this.update(ADMIN, "org-units", 999, "{\"name\":\"없음\"}")
                    .andExpect(status().isNotFound());
        }
    }

    // ------------------------------------------------------------------ 권한

    @Test
    @DisplayName("관리자 전용: 리더는 403, 로그인 없으면 401, CSRF 없으면 403")
    void adminOnly() throws Exception {
        create(LEADER, "businesses", "{\"name\":\"사업 3\"}").andExpect(status().isForbidden());
        create(LEADER, "areas", "{\"code\":\"area3\",\"name\":\"영역 3\"}").andExpect(status().isForbidden());
        update(LEADER, "org-units", 1, "{\"name\":\"바꿈\"}").andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/businesses").with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"사업 3\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/businesses").cookie(loginAs(ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"사업 3\"}"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT count(*) FROM business").query(Integer.class).single()).isEqualTo(2);
    }
}
