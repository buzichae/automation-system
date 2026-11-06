package com.rocket.portal.auth;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F01 로그인·승인 대기·비활성 거부 (01-auth.md, 질의응답 12·40·41번).
 * 실제 PostgreSQL(테스트 컨테이너) + 세션 DB 저장 + Security 필터를 모두 거친다.
 */
// 실제 웹 서버를 띄워야 세션 쿠키 설정(HttpOnly, SameSite)이 적용된다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "auth.mode=test",
        "auth.test-password=" + AuthApiTest.PASSWORD,
        "auth.session-max-age=12h"
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AuthApiTest.ClockOverride.class})
class AuthApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";

    private static final String SESSION = "SESSION";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private MutableClock clock;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockOverride {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-11-05T00:00:00Z"), ClockConfig.KST);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(Instant.parse("2026-11-05T00:00:00Z"));
        reset.reset();   // 테스트 컨테이너 DB 의 업무 테이블 비우기 (ID 1부터)
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1), ('조직 단위 2', 2);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1), ('area2', '영역 2', 2);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('wait01@example.com', '대기 1', 'PENDING', NULL),
                    ('user99@example.com', '비활성 1', 'INACTIVE', 1);
                INSERT INTO user_area (user_id, area_id) VALUES (1, 2), (1, 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ASSIGNEE', NULL, NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1),
                    (2, 'LEADER', 'AREA', 2);
                """).update();
    }

    // ------------------------------------------------------------------ 도우미

    /**
     * 프론트와 같은 방식의 CSRF: XSRF-TOKEN 쿠키 값과 같은 값을 X-XSRF-TOKEN 헤더로 보낸다.
     * (Spring Security 테스트 도우미 csrf() 는 Security 설정을 테스트용으로 바꿔 두어 다른 테스트에 영향을 주므로 쓰지 않음)
     */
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

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").with(xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    /** 로그인하고 세션 쿠키를 돌려받는다 */
    private Cookie loginCookie(String email) throws Exception {
        MvcResult result = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
        Cookie session = result.getResponse().getCookie(SESSION);
        assertThat(session).as("SESSION 쿠키").isNotNull();
        return session;
    }

    private void setStatus(String email, String status) {
        jdbc.sql("UPDATE app_user SET status = :status WHERE email = :email")
                .param("status", status).param("email", email).update();
    }

    // ------------------------------------------------------------------ 로그인

    @Nested
    @DisplayName("로그인")
    class Login {

        @Test
        @DisplayName("활성 계정: 200, 소속·영역·역할을 이름으로 돌려주고 세션 쿠키 발급")
        void activeUser() throws Exception {
            login("lead01@example.com", PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(cookie().exists(SESSION))
                    .andExpect(cookie().httpOnly(SESSION, true))
                    .andExpect(cookie().sameSite(SESSION, "Lax"))
                    .andExpect(jsonPath("$.user.email").value("lead01@example.com"))
                    .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 1"))
                    .andExpect(jsonPath("$.user.roles.length()").value(2))
                    .andExpect(jsonPath("$.user.roles[0].role").value("LEADER"))
                    .andExpect(jsonPath("$.user.roles[0].scopeType").value("ORG_UNIT"))
                    .andExpect(jsonPath("$.user.roles[0].scopeValue").value("조직 단위 1"))
                    .andExpect(jsonPath("$.user.roles[1].scopeType").value("AREA"))
                    .andExpect(jsonPath("$.user.roles[1].scopeValue").value("영역 2"));

            assertThat(jdbc.sql("SELECT last_login_at IS NOT NULL FROM app_user WHERE email = 'lead01@example.com'")
                    .query(Boolean.class).single()).isTrue();
        }

        @Test
        @DisplayName("담당자: 영역은 영역 순서대로, 범위 값은 null")
        void assigneeAreasInOrder() throws Exception {
            login("user01@example.com", PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.areas[0]").value("영역 1"))
                    .andExpect(jsonPath("$.user.areas[1]").value("영역 2"))
                    .andExpect(jsonPath("$.user.roles[0].role").value("ASSIGNEE"))
                    .andExpect(jsonPath("$.user.roles[0].scopeType").isEmpty())
                    .andExpect(jsonPath("$.user.roles[0].scopeValue").isEmpty());
        }

        @Test
        @DisplayName("이메일 대소문자는 구분하지 않는다")
        void emailNormalized() throws Exception {
            login("User01@Example.COM", PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.email").value("user01@example.com"));
        }

        @Test
        @DisplayName("처음 보는 이메일: 승인 대기 계정을 만들고 200 (역할 없음)")
        void newEmailBecomesPending() throws Exception {
            login("new01@example.com", PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(cookie().exists(SESSION))
                    .andExpect(jsonPath("$.user.status").value("PENDING"))
                    .andExpect(jsonPath("$.user.name").value("new01"))
                    .andExpect(jsonPath("$.user.orgUnit").isEmpty())
                    .andExpect(jsonPath("$.user.roles").isEmpty());

            assertThat(jdbc.sql("SELECT status FROM app_user WHERE email = 'new01@example.com'")
                    .query(String.class).single()).isEqualTo("PENDING");
        }

        @Test
        @DisplayName("비활성 계정: 403 ACCOUNT_INACTIVE, 세션을 만들지 않는다")
        void inactiveRejected() throws Exception {
            login("user99@example.com", PASSWORD)
                    .andExpect(status().isForbidden())
                    .andExpect(cookie().doesNotExist(SESSION))
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_INACTIVE"))
                    .andExpect(jsonPath("$.error.message").value("비활성화된 계정입니다."))
                    .andExpect(jsonPath("$.error.fields").isEmpty());
        }

        @Test
        @DisplayName("비밀번호가 틀리면 401 INVALID_CREDENTIALS, 처음 보는 이메일이어도 계정을 만들지 않는다")
        void wrongPassword() throws Exception {
            login("user01@example.com", "wrong").andExpect(status().isUnauthorized())
                    .andExpect(cookie().doesNotExist(SESSION))
                    .andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));
            login("stranger@example.com", "wrong").andExpect(status().isUnauthorized());
            // 비밀번호가 틀리면 비활성 여부도 알려 주지 않는다
            login("user99@example.com", "wrong").andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));

            assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email = 'stranger@example.com'")
                    .query(Integer.class).single()).isZero();
        }

        @Test
        @DisplayName("허용 도메인이 정해져 있으면 다른 도메인은 403 DOMAIN_NOT_ALLOWED")
        void domainNotAllowed() throws Exception {
            // setting 은 한 줄짜리 테이블
            jdbc.sql("UPDATE setting SET allowed_login_domains = '[\"example.com\"]'::jsonb"
                    + " WHERE id = (SELECT min(id) FROM setting)").update();

            login("someone@other.com", PASSWORD)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("DOMAIN_NOT_ALLOWED"));
            login("user01@EXAMPLE.com", PASSWORD).andExpect(status().isOk());
        }

        @Test
        @DisplayName("입력값이 잘못되면 400 VALIDATION_FAILED 와 필드별 메시지")
        void validation() throws Exception {
            mvc.perform(post("/api/auth/login").with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"not-an-email\",\"password\":\"\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.fields.length()").value(2));

            mvc.perform(post("/api/auth/login").with(xsrf()).contentType(MediaType.APPLICATION_JSON).content("{"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }

        @Test
        @DisplayName("다시 로그인하면 세션 ID 를 새로 발급한다 (세션 고정 방지)")
        void sessionIdChangesOnLogin() throws Exception {
            Cookie first = loginCookie("user01@example.com");

            MvcResult second = mvc.perform(post("/api/auth/login").with(xsrf()).cookie(first)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"lead01@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().isOk()).andReturn();

            Cookie renewed = second.getResponse().getCookie(SESSION);
            assertThat(renewed).isNotNull();
            assertThat(renewed.getValue()).isNotEqualTo(first.getValue());
            mvc.perform(get("/api/me").cookie(renewed)).andExpect(jsonPath("$.user.email").value("lead01@example.com"));
        }
    }

    // ------------------------------------------------------------------ 세션·승인 대기·비활성

    @Nested
    @DisplayName("로그인 후")
    class AfterLogin {

        @Test
        @DisplayName("로그인하지 않으면 401 UNAUTHENTICATED")
        void unauthenticated() throws Exception {
            mvc.perform(get("/api/me"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                    .andExpect(jsonPath("$.error.message").value("로그인이 필요합니다."));
        }

        @Test
        @DisplayName("GET /api/me 는 세션 쿠키로 내 정보를 돌려준다")
        void me() throws Exception {
            Cookie session = loginCookie("user01@example.com");

            mvc.perform(get("/api/me").cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.email").value("user01@example.com"))
                    .andExpect(jsonPath("$.user.orgUnit").value("조직 단위 1"));
        }

        @Test
        @DisplayName("승인 대기: /api/me 는 되고, 다른 API 는 403 ACCOUNT_PENDING")
        void pendingBlocked() throws Exception {
            Cookie session = loginCookie("wait01@example.com");

            mvc.perform(get("/api/me").cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.status").value("PENDING"));
            mvc.perform(get("/api/tasks/my").cookie(session))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_PENDING"));
            mvc.perform(post("/api/tasks/1/complete").with(xsrf()).cookie(session))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_PENDING"));
        }

        @Test
        @DisplayName("승인되면 다시 로그인하지 않아도 바로 다음 요청부터 쓸 수 있다")
        void approvedWithoutRelogin() throws Exception {
            Cookie session = loginCookie("wait01@example.com");
            setStatus("wait01@example.com", "ACTIVE");

            // 아직 없는 API 라서 404 — 승인 대기 차단(403)을 통과했다는 뜻
            mvc.perform(get("/api/tasks/my").cookie(session))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        }

        @Test
        @DisplayName("41번: 로그인 중 비활성으로 바뀌면 바로 다음 요청부터 403 ACCOUNT_INACTIVE, 세션도 끝난다")
        void deactivatedDuringSession() throws Exception {
            Cookie session = loginCookie("user01@example.com");
            setStatus("user01@example.com", "INACTIVE");

            mvc.perform(get("/api/me").cookie(session))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("ACCOUNT_INACTIVE"));

            // 다시 활성이 되어도 끝난 세션은 쓸 수 없다
            setStatus("user01@example.com", "ACTIVE");
            mvc.perform(get("/api/me").cookie(session)).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("41번: 계속 사용해도 로그인 후 12시간이 지나면 401, 그 전에는 유지")
        void absoluteMaxAge() throws Exception {
            Cookie session = loginCookie("user01@example.com");

            clock.advance(Duration.ofHours(11).plusMinutes(59));
            mvc.perform(get("/api/me").cookie(session)).andExpect(status().isOk());

            clock.advance(Duration.ofMinutes(2));
            mvc.perform(get("/api/me").cookie(session))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
        }

        @Test
        @DisplayName("로그아웃: 204, 이후 같은 세션은 401")
        void logout() throws Exception {
            Cookie session = loginCookie("user01@example.com");

            mvc.perform(post("/api/auth/logout").with(xsrf()).cookie(session)).andExpect(status().isNoContent());
            mvc.perform(get("/api/me").cookie(session)).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("승인 대기 계정도 로그아웃할 수 있다")
        void pendingCanLogout() throws Exception {
            Cookie session = loginCookie("wait01@example.com");
            mvc.perform(post("/api/auth/logout").with(xsrf()).cookie(session)).andExpect(status().isNoContent());
        }

        @Test
        @DisplayName("사람 세션으로는 연동 API 를 부를 수 없다 (403)")
        void integrationApiDeniedForSession() throws Exception {
            Cookie session = loginCookie("lead01@example.com");
            mvc.perform(get("/api/integration/v1/tasks").cookie(session))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        }
    }

    // ------------------------------------------------------------------ CSRF

    @Nested
    @DisplayName("CSRF")
    class Csrf {

        @Test
        @DisplayName("GET 요청에 XSRF-TOKEN 쿠키를 내려준다 (프론트가 읽을 수 있게 HttpOnly 아님)")
        void tokenCookieIssued() throws Exception {
            mvc.perform(get("/api/me"))
                    .andExpect(cookie().exists("XSRF-TOKEN"))
                    .andExpect(cookie().httpOnly("XSRF-TOKEN", false));
        }

        @Test
        @DisplayName("X-XSRF-TOKEN 헤더 없이 상태 변경 요청을 보내면 403")
        void missingToken() throws Exception {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"user01@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        }

        @Test
        @DisplayName("쿠키 값을 X-XSRF-TOKEN 헤더로 보내면 통과 (프론트 방식 그대로)")
        void cookieToHeader() throws Exception {
            Cookie xsrf = mvc.perform(get("/api/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
            assertThat(xsrf).isNotNull();

            mvc.perform(post("/api/auth/login").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"user01@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().isOk());
        }
    }
}
