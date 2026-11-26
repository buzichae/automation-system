package com.rocket.portal.master;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.master.service.HolidaySyncService;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.rocket.portal.task.service.TaskGenerationService;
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
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 공휴일 갱신 POST /api/admin/holidays/sync 와 자동 갱신 (06-admin-users-master.md, F13, 25번).
 * 특일 정보 API 는 가짜 서버(해마다 응답을 정함)로 바꾼다. 오늘은 2026-11-09(월) KST.
 * <pre>
 * 진행 중 과정(11-02 시작) 템플릿 1: 시작일 + 18일 = 11-20(금) 미완료 ← 11-20 이 공휴일이 되면 11-19 로
 * 처음 holiday 표: 2026-03-03 API(없어질 날), 2026-12-25 API「공휴일 1」(이름 바뀔 날), 2026-10-01 MANUAL「회사 휴무일」
 * </pre>
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + HolidaySyncApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, HolidaySyncApiTest.ClockOverride.class})
class HolidaySyncApiTest {

    /** 테스트 전용 값 (실제 비밀번호·키 아님) */
    static final String PASSWORD = "test-only-password";
    private static final String KEY = "test-only-key%2B";

    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");
    private static final long RUNNING = 1;
    private static final String ADMIN = "admin01@example.com";

    // ------------------------------------------------------------------ 가짜 특일 정보 API

    private static final HttpServer SERVER;
    /** 해 → 응답 본문 (없으면 빈 목록) */
    private static final Map<Integer, String> RESPONSES = new ConcurrentHashMap<>();
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final Pattern YEAR = Pattern.compile("solYear=(\\d{4})");

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        SERVER.createContext("/getRestDeInfo", exchange -> {
            CALLS.incrementAndGet();
            String query = exchange.getRequestURI().getRawQuery();
            int code = 200;
            String body;
            if (!query.startsWith("serviceKey=" + KEY + "&")) {
                body = "<OpenAPI_ServiceResponse>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</OpenAPI_ServiceResponse>";
            } else {
                Matcher m = YEAR.matcher(query);
                body = RESPONSES.getOrDefault(m.find() ? Integer.parseInt(m.group(1)) : 0, items("\"\""));
                if (body.startsWith("HTTP ")) {
                    code = Integer.parseInt(body.substring(5));
                    body = "";
                }
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        SERVER.start();
    }

    @DynamicPropertySource
    static void holidayApi(DynamicPropertyRegistry registry) {
        registry.add("holiday.api-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/getRestDeInfo");
        registry.add("holiday.api-key", () -> KEY);
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    private static String items(String items) {
        return """
                {"response":{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."},
                 "body":{"items":%s,"numOfRows":100,"pageNo":1,"totalCount":0}}}""".formatted(items);
    }

    private static String day(String yyyymmdd, String name) {
        return "{\"locdate\":" + yyyymmdd + ",\"dateName\":\"" + name + "\",\"isHoliday\":\"Y\"}";
    }

    // ------------------------------------------------------------------ 준비

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private TaskGenerationService taskGeneration;
    @Autowired
    private HolidaySyncService syncService;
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
        RESPONSES.clear();
        CALLS.set(0);
        reset.reset();
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES ('admin01@example.com', '관리자 1', 'ACTIVE', NULL);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES (1, 'ADMIN', 'ALL', NULL);
                INSERT INTO business (name) VALUES ('사업 1');
                INSERT INTO course (business_id, external_key, name, start_date, end_date, length_type, org_unit_id)
                    VALUES (1, 'C-1', '진행 중 과정', '2026-11-02', '2026-12-31', 'SHORT', 1);
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, tags, base_date_type,
                                           requires_leader_check, sort_order)
                    VALUES (1, 'T1', '할 일 1', '운영', 1, '[]', 'START_DATE', false, 1);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days)
                    VALUES (1, 'DEFAULT', '', 18);
                INSERT INTO holiday (holiday_date, name, source) VALUES
                    ('2026-03-03', '없어질 날', 'API'),
                    ('2026-12-25', '공휴일 1', 'API'),
                    ('2026-10-01', '회사 휴무일', 'MANUAL');
                """).update();
        taskGeneration.generateForNewCourse(RUNNING);
    }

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

    private Cookie login() throws Exception {
        Cookie session = mvc.perform(post("/api/auth/login").with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ADMIN + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
        assertThat(session).as("SESSION 쿠키").isNotNull();
        return session;
    }

    private ResultActions sync() throws Exception {
        return mvc.perform(post("/api/admin/holidays/sync").cookie(login()).with(xsrf()));
    }

    private ResultActions syncStatus() throws Exception {
        return mvc.perform(get("/api/admin/holidays/sync-status").cookie(login()));
    }

    /** 날짜 → 「이름 출처」 */
    private Map<String, String> holidays() {
        Map<String, String> map = new TreeMap<>();
        jdbc.sql("SELECT holiday_date, name, source FROM holiday").query((rs, n) ->
                map.put(rs.getString("holiday_date"), rs.getString("name") + " " + rs.getString("source"))).list();
        return map;
    }

    private Map<String, Object> task1() {
        return jdbc.sql("SELECT due_date, shift_reason FROM task WHERE course_id = :c AND template_id = 1")
                .param("c", RUNNING).query().singleRow();
    }

    private int auditCount() {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'HOLIDAY_SYNC'").query(Integer.class).single();
    }

    private void standardYears() {
        RESPONSES.put(2026, items("{\"item\":[" + String.join(",",
                day("20261001", "공휴일 0"),       // 회사 휴무일 날 → 넣지 않음
                day("20261120", "공휴일 2"),       // 새 날 → 할 일 마감 11-20 → 11-19
                day("20261225", "기독탄신일")) + "]}"));
        RESPONSES.put(2027, items("{\"item\":" + day("20270101", "1월1일") + "}"));   // 하나면 객체
    }

    // ------------------------------------------------------------------ 테스트

    @Test
    @DisplayName("성공: 새 날 추가·없어진 날 삭제·이름 변경, 회사 휴무일은 그대로, 마감 재계산·감사 로그·상태 SUCCESS")
    void syncApplies() throws Exception {
        assertThat(task1().get("due_date").toString()).isEqualTo("2026-11-20");
        standardYears();

        sync().andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.added").value(2))
                .andExpect(jsonPath("$.removed").value(1))
                .andExpect(jsonPath("$.ranAt").value("2026-11-09T09:00:00+09:00"))
                .andExpect(jsonPath("$.recalculatedTasks").value(1));

        assertThat(holidays()).containsExactly(
                Map.entry("2026-10-01", "회사 휴무일 MANUAL"),
                Map.entry("2026-11-20", "공휴일 2 API"),
                Map.entry("2026-12-25", "기독탄신일 API"),
                Map.entry("2027-01-01", "1월1일 API"));
        Map<String, Object> moved = task1();
        assertThat(moved.get("due_date").toString()).isEqualTo("2026-11-19");
        assertThat(moved.get("shift_reason")).isEqualTo("공휴일 2");

        assertThat(auditCount()).isOne();
        Map<String, Object> log = jdbc.sql("SELECT actor_id, target_type, changes::text AS changes FROM audit_log WHERE action = 'HOLIDAY_SYNC'")
                .query().singleRow();
        assertThat(log.get("actor_id")).isEqualTo(1L);
        assertThat(log.get("target_type")).isEqualTo("HOLIDAY");
        assertThat(log.get("changes").toString()).contains("\"renamed\": 1", "2026-03-03", "\"recalculatedTasks\": 1");
        mvc.perform(get("/api/admin/audit").param("action", "HOLIDAY_SYNC").cookie(login()))
                .andExpect(jsonPath("$.items[0].detail").value("공휴일 갱신 · 추가 2 · 삭제 1"));

        syncStatus().andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.lastRunAt").value("2026-11-09T09:00:00+09:00"))
                .andExpect(jsonPath("$.message").value("추가 2 · 삭제 1 · 이름 변경 1 · 마감 재계산 1"))
                .andExpect(jsonPath("$.keyConfigured").value(true));

        // 같은 응답으로 다시: 바뀐 것 없음, 감사 로그 안 늘어남
        sync().andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0))
                .andExpect(jsonPath("$.removed").value(0))
                .andExpect(jsonPath("$.recalculatedTasks").value(0));
        assertThat(auditCount()).isOne();
    }

    @Test
    @DisplayName("내년이 아직 빈 목록이면 내년 공휴일은 그대로 두고 올해만 맞춘다")
    void nextYearEmptyKept() throws Exception {
        jdbc.sql("INSERT INTO holiday (holiday_date, name, source) VALUES ('2027-01-01', '이미 있던 날', 'API')").update();
        RESPONSES.put(2026, items("{\"item\":" + day("20261225", "공휴일 1") + "}"));

        sync().andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0))
                .andExpect(jsonPath("$.removed").value(1));
        assertThat(holidays()).containsExactly(
                Map.entry("2026-10-01", "회사 휴무일 MANUAL"),
                Map.entry("2026-12-25", "공휴일 1 API"),
                Map.entry("2027-01-01", "이미 있던 날 API"));
    }

    @Test
    @DisplayName("실패: 올해 빈 목록·읽을 수 없는 응답·오류 응답은 502, 아무것도 안 바꾸고 상태 FAILED")
    void failuresKeepList() throws Exception {
        Map<String, String> before = holidays();

        sync().andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("HOLIDAY_SYNC_FAILED"))
                .andExpect(jsonPath("$.error.message").value("2026년 공휴일을 받지 못했습니다. 기존 목록을 유지합니다."));

        RESPONSES.put(2026, "<OpenAPI_ServiceResponse>ERROR</OpenAPI_ServiceResponse>");
        sync().andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.message")
                        .value("공휴일 API 응답을 읽을 수 없습니다. 서비스 키를 확인해 주세요. 기존 목록을 유지합니다."));

        // 올해는 받았지만 내년에서 오류 → 올해도 바꾸지 않는다
        standardYears();
        RESPONSES.put(2027, "HTTP 503");
        sync().andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.message").value("공휴일 API 가 오류를 응답했습니다. (응답 503) 기존 목록을 유지합니다."));

        assertThat(holidays()).isEqualTo(before);
        assertThat(task1().get("due_date").toString()).isEqualTo("2026-11-20");
        assertThat(auditCount()).isZero();
        syncStatus().andExpect(jsonPath("$.result").value("FAILED"))
                .andExpect(jsonPath("$.message").value("공휴일 API 가 오류를 응답했습니다. (응답 503) 기존 목록을 유지합니다."));
    }

    @Test
    @DisplayName("자동 갱신: 처음엔 바로, 성공 뒤 하루, 실패 뒤 1시간이 지나야 다시 (감사 로그는 사람 없이)")
    void runIfDue() {
        standardYears();
        syncService.runIfDue();
        assertThat(CALLS.get()).isEqualTo(2);   // 올해·내년
        assertThat(holidays()).containsKey("2026-11-20");
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'HOLIDAY_SYNC' AND actor_id IS NULL")
                .query(Integer.class).single()).isOne();

        clock.set(TODAY.plus(Duration.ofHours(23)));
        syncService.runIfDue();
        assertThat(CALLS.get()).isEqualTo(2);

        clock.set(TODAY.plus(Duration.ofDays(1)));
        RESPONSES.remove(2026);   // 이번엔 실패 (올해 빈 목록)
        syncService.runIfDue();
        assertThat(CALLS.get()).isEqualTo(3);
        assertThat(holidays()).containsKey("2026-11-20");   // 실패해도 그대로

        clock.set(TODAY.plus(Duration.ofDays(1)).plus(Duration.ofMinutes(59)));
        syncService.runIfDue();
        assertThat(CALLS.get()).isEqualTo(3);

        clock.set(TODAY.plus(Duration.ofDays(1)).plus(Duration.ofHours(1)));
        syncService.runIfDue();
        assertThat(CALLS.get()).isEqualTo(4);
    }
}
