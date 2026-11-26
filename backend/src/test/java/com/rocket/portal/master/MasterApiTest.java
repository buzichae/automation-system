package com.rocket.portal.master;

import com.rocket.portal.common.time.ClockConfig;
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
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 기준 정보 목록 GET /api/areas, /api/org-units, /api/businesses, /api/holidays (01-auth.md) */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + MasterApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MasterApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;

    @BeforeEach
    void setUp() {
        reset.reset();
        // 순서(order)를 일부러 ID 와 다르게 넣어 정렬을 확인한다
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order, is_active, is_public) VALUES
                    ('조직 단위 2', 2, true, false),
                    ('조직 단위 1', 1, true, false),
                    ('조직 단위 4 (종료)', 4, true, true);
                INSERT INTO area (code, name, sort_order, allow_cross_area_view, delegation_enabled, is_active) VALUES
                    ('area3', '영역 3', 3, false, true, true),
                    ('area1', '영역 1', 1, true, true, true),
                    ('area2', '영역 2', 2, true, false, false);
                INSERT INTO business (name, sort_order, is_active) VALUES
                    ('사업 2', 2, true),
                    ('사업 1', 1, true),
                    ('사업 3', 3, false);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES ('user01@example.com', '담당자 1', 'ACTIVE', 2);
                INSERT INTO user_role (user_id, role) VALUES (1, 'ASSIGNEE');
                INSERT INTO holiday (holiday_date, name, source) VALUES
                    ('2041-01-01', '공휴일 2', 'API'),
                    ('2040-12-25', '공휴일 1', 'API'),
                    ('2041-04-02', '회사 휴무일 1', 'MANUAL'),
                    ('2042-01-01', '공휴일 3', 'API');
                """).update();
        // 올해(KST) 기본값 확인용
        jdbc.sql("INSERT INTO holiday (holiday_date, name, source) VALUES (:d, '올해 휴무일', 'MANUAL')")
                .param("d", LocalDate.of(LocalDate.now(ClockConfig.KST).getYear(), 6, 15)).update();
    }

    private Cookie login() throws Exception {
        String token = UUID.randomUUID().toString();
        Cookie session = mvc.perform(post("/api/auth/login")
                        .cookie(new Cookie("XSRF-TOKEN", token)).header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user01@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
        assertThat(session).isNotNull();
        return session;
    }

    @Test
    @DisplayName("영역 목록: 순서대로, 다른 영역 열람·맡기기·사용 여부 포함 (사용 안 함도 준다)")
    void areas() throws Exception {
        mvc.perform(get("/api/areas").cookie(login()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].name").value("영역 1"))
                .andExpect(jsonPath("$.items[0].code").value("area1"))
                .andExpect(jsonPath("$.items[0].order").value(1))
                .andExpect(jsonPath("$.items[0].canViewOtherAreas").value(true))
                .andExpect(jsonPath("$.items[1].delegationEnabled").value(false))
                .andExpect(jsonPath("$.items[1].active").value(false))
                .andExpect(jsonPath("$.items[2].canViewOtherAreas").value(false));
    }

    @Test
    @DisplayName("조직 단위 목록: 순서대로, 전체 공개(isPublic) 포함")
    void orgUnits() throws Exception {
        mvc.perform(get("/api/org-units").cookie(login()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].name").value("조직 단위 1"))
                .andExpect(jsonPath("$.items[0].isPublic").value(false))
                .andExpect(jsonPath("$.items[2].isPublic").value(true))
                .andExpect(jsonPath("$.items[2].active").value(true));
    }

    @Test
    @DisplayName("사업 목록: 순서대로, 사용 안 함도 준다")
    void businesses() throws Exception {
        mvc.perform(get("/api/businesses").cookie(login()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].name").value("사업 1"))
                .andExpect(jsonPath("$.items[0].order").value(1))
                .andExpect(jsonPath("$.items[0].active").value(true))
                .andExpect(jsonPath("$.items[1].name").value("사업 2"))
                .andExpect(jsonPath("$.items[2].active").value(false));
    }

    @Test
    @DisplayName("공휴일 목록: 그해 것만 날짜순, 출처(API·MANUAL) 포함")
    void holidays() throws Exception {
        mvc.perform(get("/api/holidays").param("year", "2041").cookie(login()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").isNumber())
                .andExpect(jsonPath("$.items[0].date").value("2041-01-01"))
                .andExpect(jsonPath("$.items[0].name").value("공휴일 2"))
                .andExpect(jsonPath("$.items[0].source").value("API"))
                .andExpect(jsonPath("$.items[1].date").value("2041-04-02"))
                .andExpect(jsonPath("$.items[1].source").value("MANUAL"));
    }

    @Test
    @DisplayName("공휴일 목록: year 없으면 올해(KST), 범위 밖·숫자 아니면 400")
    void holidaysYear() throws Exception {
        Cookie session = login();
        mvc.perform(get("/api/holidays").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.name == '올해 휴무일')]").isNotEmpty());
        mvc.perform(get("/api/holidays").param("year", "1999").cookie(session))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/holidays").param("year", "abc").cookie(session))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/areas")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/org-units")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/businesses")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/holidays")).andExpect(status().isUnauthorized());
    }
}
