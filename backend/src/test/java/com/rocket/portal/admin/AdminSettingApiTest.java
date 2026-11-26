package com.rocket.portal.admin;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 설정 API (08-admin-system.md, 질의응답 30번).
 * 알림은 테스트 안에 띄운 가짜 웹훅 서버(디스코드 형식)로 보낸다. 실제 메신저로는 보내지 않는다.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + AdminSettingApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AdminSettingApiTest.ClockOverride.class})
class AdminSettingApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant NOW = Instant.parse("2026-11-13T01:30:00Z");   // 10:30 KST
    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com";

    /** 가짜 웹훅: 받은 본문을 모으고, responseStatus 로 응답한다 */
    private static final HttpServer WEBHOOK;
    private static final List<String> RECEIVED = new CopyOnWriteArrayList<>();
    private static final AtomicInteger RESPONSE_STATUS = new AtomicInteger(204);

    static {
        try {
            WEBHOOK = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        WEBHOOK.createContext("/hook", exchange -> {
            RECEIVED.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(RESPONSE_STATUS.get(), -1);
            exchange.close();
        });
        WEBHOOK.start();
    }

    @DynamicPropertySource
    static void webhook(DynamicPropertyRegistry registry) {
        registry.add("alert.webhook-url",
                () -> "http://127.0.0.1:" + WEBHOOK.getAddress().getPort() + "/hook");
    }

    @AfterAll
    static void stopWebhook() {
        WEBHOOK.stop(0);
    }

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
            return new MutableClock(NOW, ClockConfig.KST);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(NOW);
        reset.reset();
        RECEIVED.clear();
        RESPONSE_STATUS.set(204);
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL), (2, 'LEADER', 'ORG_UNIT', 1);
                UPDATE setting SET allowed_login_domains = '["example.com"]'::jsonb WHERE id = 1;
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

    private ResultActions getSettings(String as) throws Exception {
        return mvc.perform(get("/api/admin/settings").cookie(loginAs(as)));
    }

    private ResultActions patchSettings(String as, String body) throws Exception {
        return mvc.perform(patch("/api/admin/settings").cookie(loginAs(as)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions alertTest(String as) throws Exception {
        return mvc.perform(post("/api/admin/settings/alert-test").cookie(loginAs(as)).with(xsrf()));
    }

    private int auditCount() {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'SETTING_UPDATE'").query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 조회·변경

    @Test
    @DisplayName("조회: 기본값과 환경변수 값, 웹훅은 설정 여부만 (주소는 안 줌)")
    void get_() throws Exception {
        getSettings(ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authMode").value("test"))
                .andExpect(jsonPath("$.allowedDomains", contains("example.com")))
                .andExpect(jsonPath("$.alertChannel").value("DISCORD"))
                .andExpect(jsonPath("$.webhookConfigured").value(true))
                .andExpect(jsonPath("$.alertSendTime").value("09:00"))
                .andExpect(jsonPath("$.dueSoonBusinessDays").value(3))
                .andExpect(jsonPath("$.timezone").value("Asia/Seoul"))
                .andExpect(jsonPath("$.questionLogRetentionDays").value(nullValue()))
                .andExpect(jsonPath("$.webhookUrl").doesNotExist());
    }

    @Test
    @DisplayName("변경: 보낸 항목만 바뀌고, 도메인은 소문자·「@」 제거·중복 제거, 감사 로그엔 바뀐 항목만")
    void update() throws Exception {
        patchSettings(ADMIN, """
                {"allowedDomains":[" Example.com ","@corp.example.org","example.com"],
                 "alertSendTime":"08:30","dueSoonBusinessDays":2,"questionLogRetentionDays":180,
                 "somethingNew":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedDomains", contains("example.com", "corp.example.org")))
                .andExpect(jsonPath("$.alertSendTime").value("08:30"))
                .andExpect(jsonPath("$.dueSoonBusinessDays").value(2))
                .andExpect(jsonPath("$.questionLogRetentionDays").value(180));

        var row = jdbc.sql("SELECT due_soon_business_days, alert_send_time::text AS t, updated_by FROM setting")
                .query().singleRow();
        assertThat(row).containsEntry("due_soon_business_days", 2).containsEntry("t", "08:30:00")
                .containsEntry("updated_by", 1L);
        var audit = jdbc.sql("""
                        SELECT target_type, target_id, actor_id, changes -> 'before' ->> 'dueSoonBusinessDays' AS before_days,
                               changes -> 'after' ->> 'alertSendTime' AS after_time,
                               jsonb_exists(changes -> 'before', 'allowedDomains') AS domains_changed
                          FROM audit_log WHERE action = 'SETTING_UPDATE'""")
                .query().singleRow();
        assertThat(audit).containsEntry("target_type", "SETTING").containsEntry("target_id", 1L)
                .containsEntry("actor_id", 1L).containsEntry("before_days", "3").containsEntry("after_time", "08:30")
                .containsEntry("domains_changed", true);

        // 일부만 보내면 나머지는 그대로, 보관 일수 null 은 「삭제 안 함」으로
        patchSettings(ADMIN, "{\"questionLogRetentionDays\":null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questionLogRetentionDays").value(nullValue()))
                .andExpect(jsonPath("$.dueSoonBusinessDays").value(2));
        // 빈 배열은 「제한 없음」
        patchSettings(ADMIN, "{\"allowedDomains\":[]}")
                .andExpect(jsonPath("$.allowedDomains", empty()));
        assertThat(auditCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("같은 값만 보내면 200 이고 감사 로그·수정 기록은 남지 않는다")
    void noChange() throws Exception {
        patchSettings(ADMIN, "{\"dueSoonBusinessDays\":3,\"alertSendTime\":\"09:00\"}")
                .andExpect(status().isOk());
        assertThat(auditCount()).isZero();
        assertThat(jdbc.sql("SELECT updated_by FROM setting").query(Long.class).optional()).isEmpty();
    }

    @Test
    @DisplayName("400: 읽기 전용 항목, 바꿀 항목 없음, 형식·범위 오류. 하나라도 틀리면 아무것도 안 바뀜")
    void errors() throws Exception {
        for (String body : List.of(
                "{\"alertChannel\":\"SLACK\"}",
                "{\"timezone\":\"UTC\",\"dueSoonBusinessDays\":2}",
                "{\"authMode\":\"google\"}",
                "{\"webhookConfigured\":false}")) {
            patchSettings(ADMIN, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.message", containsString("읽기 전용 항목은 바꿀 수 없습니다.")));
        }
        patchSettings(ADMIN, "{\"questionLogRetentionDays\":0}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("보관 일수는 1 이상이어야 합니다."));
        for (String body : List.of(
                "{}",
                "[]",
                "{\"alertSendTime\":\"9:00\"}",
                "{\"alertSendTime\":\"24:00\"}",
                "{\"dueSoonBusinessDays\":-1}",
                "{\"dueSoonBusinessDays\":31}",
                "{\"dueSoonBusinessDays\":\"3\"}",
                "{\"dueSoonBusinessDays\":2.5}",
                "{\"allowedDomains\":\"example.com\"}",
                "{\"allowedDomains\":[\"not a domain\"]}",
                "{\"allowedDomains\":[\"localhost\"]}",
                "{\"dueSoonBusinessDays\":2,\"allowedDomains\":[1]}")) {
            int status = patchSettings(ADMIN, body).andReturn().getResponse().getStatus();
            assertThat(status).as(body).isEqualTo(400);
        }
        getSettings(ADMIN).andExpect(jsonPath("$.dueSoonBusinessDays").value(3));
        assertThat(auditCount()).isZero();
    }

    // ------------------------------------------------------------------ 알림 테스트

    @Test
    @DisplayName("알림 테스트: 설정된 채널(디스코드 형식 content)로 한 번 보내고 200 {sent:true}")
    void alertTestSent() throws Exception {
        alertTest(ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(true));
        assertThat(RECEIVED).hasSize(1);
        assertThat(RECEIVED.getFirst()).startsWith("{\"content\":\"[업무관리 포털] 알림 테스트입니다. (2026-11-13 10:30 KST)");
    }

    @Test
    @DisplayName("메신저가 받지 않으면 502 ALERT_SEND_FAILED (이유 포함, 웹훅 주소는 안 보임)")
    void alertTestFailed() throws Exception {
        RESPONSE_STATUS.set(500);
        alertTest(ADMIN)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("ALERT_SEND_FAILED"))
                .andExpect(jsonPath("$.error.message", containsString("알림 발송에 실패했습니다.")))
                .andExpect(jsonPath("$.error.message", containsString("500")))
                .andExpect(jsonPath("$.error.message", org.hamcrest.Matchers.not(containsString("127.0.0.1"))));
    }

    @Test
    @DisplayName("관리자만: 리더는 조회·변경·알림 테스트 모두 403")
    void adminOnly() throws Exception {
        getSettings(LEADER).andExpect(status().isForbidden());
        patchSettings(LEADER, "{\"dueSoonBusinessDays\":2}").andExpect(status().isForbidden());
        alertTest(LEADER).andExpect(status().isForbidden());
        assertThat(RECEIVED).isEmpty();
    }
}
