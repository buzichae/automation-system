package com.rocket.portal.ask;

import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** NLP 가 꺼져 있으면 503 NLP_UNAVAILABLE (04 Errors 「Spring이 만듦」) */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + NlpProxyUnavailableTest.PASSWORD,
        "nlp.service-token=test-only-nlp-token"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NlpProxyUnavailableTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";

    @DynamicPropertySource
    static void nlp(DynamicPropertyRegistry registry) {
        // 잠깐 열었다 닫은 포트 = 아무도 듣지 않는 주소
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        registry.add("nlp.url", () -> "http://127.0.0.1:" + port);
    }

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
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES ('admin01@example.com', '관리자 1', 'ACTIVE', NULL);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES (1, 'ADMIN', 'ALL', NULL);
                """).update();
    }

    @Test
    @DisplayName("NLP 에 연결되지 않으면 503 NLP_UNAVAILABLE")
    void unavailable() throws Exception {
        String xsrf = UUID.randomUUID().toString();
        Cookie session = mvc.perform(post("/api/auth/login")
                        .cookie(new Cookie("XSRF-TOKEN", xsrf)).header("X-XSRF-TOKEN", xsrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin01@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
        assertThat(session).as("SESSION 쿠키").isNotNull();

        mvc.perform(get("/api/admin/knowledge").cookie(session))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("NLP_UNAVAILABLE"))
                .andExpect(jsonPath("$.error.message").value("물어보기 서비스에 연결할 수 없습니다."));
    }
}
