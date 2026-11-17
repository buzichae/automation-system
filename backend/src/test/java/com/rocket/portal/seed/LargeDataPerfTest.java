package com.rocket.portal.seed;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 성능 목표: 과정 300개·할 일 2만 건에서 주요 API 응답 95%가 0.5초 이하 (PROJECT_OVERVIEW 평가 항목 「성능」).
 * <p>
 * {@code ./gradlew perfTest} 로만 돈다(일반 test 에서는 태그로 뺌). 테스트용 DB(Testcontainers)에 기본 예시 데이터 +
 * 대용량({@link LargeDataSeeder}, 과정 300개)을 넣고, 역할별 주요 API 를 돌아가며 여러 번 불러 서버 처리 시간을 잰다.
 * 결과는 build/reports/perf/result.md.
 * <p>
 * MockMvc 라 네트워크·브라우저 시간은 빠진 서버 쪽 시간이다 (세션 확인·권한·SQL·JSON 은 포함).
 * 실제 HTTP 부하(동시 사용자)는 backend/perf/k6-main-apis.js 로 띄워 둔 서버에 잰다.
 */
@Tag("perf")
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + LargeDataPerfTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, LargeDataPerfTest.ClockOverride.class})
class LargeDataPerfTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-16T15:00:00Z");   // 2026-11-17 00:00 KST
    private static final long P95_LIMIT_MS = 500;
    private static final int WARMUP = 10;
    private static final int RUNS = 100;

    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com", ASSIGNEE = "user01@example.com";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private DummyDataSeeder seeder;
    @Autowired
    private LargeDataSeeder largeSeeder;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockOverride {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(TODAY, ClockConfig.KST);
        }
    }

    @Test
    @DisplayName("과정 300개·할 일 약 2만 건에서 주요 API p95 0.5초 이하")
    void mainApisWithinTarget() throws Exception {
        reset.reset();
        long seedStart = System.nanoTime();
        seeder.seed();
        Map<String, Integer> counts = largeSeeder.seed(LargeDataSeeder.DEFAULT_COURSES);
        long seedMs = (System.nanoTime() - seedStart) / 1_000_000;
        jdbc.sql("ANALYZE").update();   // 운영 DB 처럼 통계가 있는 상태에서 잰다

        int courses = count("SELECT count(*) FROM course");
        int tasks = count("SELECT count(*) FROM task");
        assertThat(courses).isGreaterThanOrEqualTo(300);
        assertThat(tasks).isGreaterThanOrEqualTo(20_000);

        Cookie admin = loginAs(ADMIN), leader = loginAs(LEADER), assignee = loginAs(ASSIGNEE);
        long middleCourse = jdbc.sql("SELECT id FROM course WHERE external_key = 'L-0150'").query(Long.class).single();
        long someTask = jdbc.sql("SELECT min(id) FROM task WHERE course_id = :c").param("c", middleCourse).query(Long.class).single();
        // 완료는 매번 다른 할 일로 (지금 미완료이고 마감이 있는, 관리자가 처리할 수 있는 할 일)
        Iterator<Long> openTasks = jdbc.sql("""
                        SELECT t.id FROM task t JOIN course c ON c.id = t.course_id
                         WHERE c.external_key LIKE 'L-%' AND t.status = 'TODO' AND t.due_date IS NOT NULL
                         ORDER BY t.id LIMIT :n""")
                .param("n", WARMUP + RUNS).query(Long.class).list().iterator();

        List<Endpoint> endpoints = new ArrayList<>();
        endpoints.add(new Endpoint("담당자", "GET /api/tasks/my", () -> get("/api/tasks/my").cookie(assignee)));
        endpoints.add(new Endpoint("담당자", "GET /api/tasks/my?scope=all&status=OVERDUE",
                () -> get("/api/tasks/my").param("scope", "all").param("status", "OVERDUE").cookie(assignee)));
        endpoints.add(new Endpoint("담당자", "GET /api/home/assignee", () -> get("/api/home/assignee").cookie(assignee)));
        endpoints.add(new Endpoint("리더", "GET /api/tasks?scope=leader", () -> get("/api/tasks").param("scope", "leader").cookie(leader)));
        endpoints.add(new Endpoint("리더", "GET /api/tasks?scope=leader&status=AWAITING_REVIEW",
                () -> get("/api/tasks").param("scope", "leader").param("status", "AWAITING_REVIEW").cookie(leader)));
        endpoints.add(new Endpoint("리더", "GET /api/home/leader", () -> get("/api/home/leader").cookie(leader)));
        endpoints.add(new Endpoint("리더", "GET /api/home/leader/feed", () -> get("/api/home/leader/feed").cookie(leader)));
        endpoints.add(new Endpoint("리더", "GET /api/courses", () -> get("/api/courses").cookie(leader)));
        endpoints.add(new Endpoint("관리자", "GET /api/tasks?scope=leader (전체)", () -> get("/api/tasks").param("scope", "leader").cookie(admin)));
        endpoints.add(new Endpoint("관리자", "GET /api/tasks?scope=leader&q=과정 (검색, 마감 늦은 순)",
                () -> get("/api/tasks").param("scope", "leader").param("q", "과정").param("sort", "dueDate,desc").cookie(admin)));
        endpoints.add(new Endpoint("관리자", "GET /api/admin/courses", () -> get("/api/admin/courses").cookie(admin)));
        endpoints.add(new Endpoint("관리자", "GET /api/courses/{id}/tasks", () -> get("/api/courses/{id}/tasks", middleCourse).cookie(admin)));
        endpoints.add(new Endpoint("관리자", "GET /api/tasks/{id}", () -> get("/api/tasks/{id}", someTask).cookie(admin)));
        endpoints.add(new Endpoint("관리자", "POST /api/tasks/{id}/complete", () -> post("/api/tasks/{id}/complete", openTasks.next())
                .cookie(admin).with(xsrf()).contentType(MediaType.APPLICATION_JSON).content("{}")));
        List<Result> results = measureAll(endpoints);

        String report = report(courses, tasks, counts, seedMs, results);
        Path out = Path.of("build/reports/perf/result.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report);
        System.out.println(report);

        assertThat(results).allSatisfy(r -> assertThat(r.p95())
                .as("%s %s p95(ms)", r.role(), r.api()).isLessThanOrEqualTo(P95_LIMIT_MS));
    }

    // ------------------------------------------------------------------ 측정

    private record Endpoint(String role, String api, Supplier<MockHttpServletRequestBuilder> request) {
    }

    /**
     * 모든 API 를 먼저 WARMUP 바퀴 예열한 뒤, RUNS 바퀴를 돌며 한 바퀴에 API 마다 한 번씩 잰다.
     * API 하나를 몰아서 재면 그 사이 잠깐의 멈춤(JIT 컴파일·GC·Docker VM)이 한 API 에만 몰려 결과가 흔들리므로 돌아가며 잰다.
     */
    private List<Result> measureAll(List<Endpoint> endpoints) throws Exception {
        for (int round = 0; round < WARMUP; round++) {
            for (Endpoint e : endpoints) {
                mvc.perform(e.request().get()).andExpect(status().isOk());
            }
        }
        long[][] micros = new long[endpoints.size()][RUNS];
        for (int round = 0; round < RUNS; round++) {
            for (int i = 0; i < endpoints.size(); i++) {
                MockHttpServletRequestBuilder request = endpoints.get(i).request().get();
                long start = System.nanoTime();
                mvc.perform(request).andExpect(status().isOk());
                micros[i][round] = (System.nanoTime() - start) / 1_000;
            }
        }
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < endpoints.size(); i++) {
            long[] ms = micros[i];
            Arrays.sort(ms);
            Endpoint e = endpoints.get(i);
            results.add(new Result(e.role(), e.api(), ms[RUNS / 2] / 1000.0, p95(ms) / 1000.0,
                    ms[RUNS - 1] / 1000.0));
        }
        return results;
    }

    /** 95 백분위 (nearest-rank) */
    private static long p95(long[] sorted) {
        int rank = (int) Math.ceil(0.95 * sorted.length);
        return sorted[Math.max(0, rank - 1)];
    }

    private record Result(String role, String api, double p50, double p95, double max) {
    }

    private static String report(int courses, int tasks, Map<String, Integer> counts, long seedMs, List<Result> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 성능 측정 결과 (./gradlew perfTest)\n\n");
        sb.append("- 데이터: 과정 ").append(courses).append("개, 할 일 ").append(tasks).append("건 (대용량 ")
                .append(counts).append(")\n");
        sb.append("- 데이터 넣는 시간: ").append(seedMs / 1000.0).append("초\n");
        sb.append("- 방법: 모든 API 를 ").append(WARMUP).append("바퀴 예열한 뒤 ").append(RUNS)
                .append("바퀴 돌아가며 API마다 한 번씩 호출, MockMvc(서버 처리 시간), 테스트용 PostgreSQL 컨테이너\n");
        sb.append("- 목표: p95 ").append(P95_LIMIT_MS).append("ms 이하\n\n");
        sb.append("| 역할 | API | p50 (ms) | p95 (ms) | 최대 (ms) | 결과 |\n|---|---|---:|---:|---:|---|\n");
        for (Result r : results) {
            sb.append("| ").append(r.role()).append(" | `").append(r.api()).append("` | ")
                    .append("%.1f".formatted(r.p50())).append(" | ").append("%.1f".formatted(r.p95())).append(" | ")
                    .append("%.1f".formatted(r.max())).append(" | ").append(r.p95() <= P95_LIMIT_MS ? "통과" : "**초과**")
                    .append(" |\n");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 도우미

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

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
}
