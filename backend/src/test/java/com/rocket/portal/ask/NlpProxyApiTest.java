package com.rocket.portal.ask;

import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 물어보기·문서 NLP 프록시 (명세서 v4 README 「물어보기 연결」, 04·07). NLP 는 가짜 서버로 바꾼다.
 * 사업 1 은 사용 중, 사업 2 는 끈 사업.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + NlpProxyApiTest.PASSWORD,
        "nlp.service-token=" + NlpProxyApiTest.TOKEN,
        "nlp.timeout=1s"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NlpProxyApiTest {

    /** 테스트 전용 값 (실제 비밀번호·토큰 아님) */
    static final String PASSWORD = "test-only-password";
    static final String TOKEN = "test-only-nlp-token";

    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com",
            MEMBER = "user01@example.com", WAITING = "wait01@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // ------------------------------------------------------------------ 가짜 NLP

    /** NLP 가 받은 요청 */
    record Received(String method, String path, String rawQuery, Headers headers, byte[] body) {
        String header(String name) {
            return headers.getFirst(name);
        }

        JsonNode context() {
            return JSON.readTree(Base64.getUrlDecoder().decode(header("X-Portal-Context")));
        }
    }

    /** NLP 가 돌려줄 응답 */
    record Reply(int status, Map<String, String> headers, byte[] body, long delayMillis) {
        static Reply json(int status, String body) {
            return new Reply(status, Map.of("Content-Type", "application/json; charset=utf-8"),
                    body.getBytes(StandardCharsets.UTF_8), 0);
        }
    }

    private static final HttpServer SERVER;
    /** "METHOD 경로" → 응답 (없으면 200 {"ok":true}) */
    private static final Map<String, Reply> REPLIES = new ConcurrentHashMap<>();
    private static final AtomicReference<Received> LAST = new AtomicReference<>();
    private static final AtomicInteger CALLS = new AtomicInteger();

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        SERVER.setExecutor(Executors.newCachedThreadPool());
        SERVER.createContext("/", exchange -> {
            CALLS.incrementAndGet();
            String path = exchange.getRequestURI().getRawPath();
            LAST.set(new Received(exchange.getRequestMethod(), path, exchange.getRequestURI().getRawQuery(),
                    exchange.getRequestHeaders(), exchange.getRequestBody().readAllBytes()));
            Reply reply = REPLIES.getOrDefault(exchange.getRequestMethod() + " " + path, Reply.json(200, "{\"ok\":true}"));
            if (reply.delayMillis() > 0) {
                try {
                    Thread.sleep(reply.delayMillis());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            reply.headers().forEach((k, v) -> exchange.getResponseHeaders().set(k, v));
            exchange.sendResponseHeaders(reply.status(), reply.body().length == 0 ? -1 : reply.body().length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(reply.body());
            }
        });
        SERVER.start();
    }

    @DynamicPropertySource
    static void nlp(DynamicPropertyRegistry registry) {
        registry.add("nlp.url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/");
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    // ------------------------------------------------------------------ 준비

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;

    @BeforeEach
    void setUp() {
        REPLIES.clear();
        LAST.set(null);
        CALLS.set(0);
        reset.reset();
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('wait01@example.com', '대기 1', 'PENDING', NULL);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL), (2, 'LEADER', 'ORG_UNIT', 1), (3, 'ASSIGNEE', NULL, NULL);
                INSERT INTO business (name, sort_order, is_active) VALUES ('사업 1', 1, true), ('사업 2', 2, false);
                """).update();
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

    private Cookie loginAs(String email) throws Exception {
        Cookie session = mvc.perform(post("/api/auth/login").with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
        assertThat(session).as("SESSION 쿠키").isNotNull();
        return session;
    }

    // ------------------------------------------------------------------ 테스트

    @Test
    @DisplayName("질문: 같은 경로·본문으로 넘기고 응답을 그대로, 헤더는 토큰·사용자 문맥·Content-Type 만 (쿠키·CSRF 안 넘김)")
    void askForwards() throws Exception {
        String question = "{\"question\":\"연차는 어떻게 신청하나요\",\"business\":\"사업 1\"}";
        String answer = "{\"kind\":\"no_answer\",\"message\":\"확인할 수 있는 답변이 없습니다.\",\"log_id\":503}";
        REPLIES.put("POST /api/ask", Reply.json(200, answer));

        mvc.perform(post("/api/ask").cookie(loginAs(MEMBER)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(question))
                .andExpect(status().isOk())
                .andExpect(content().json(answer))
                .andExpect(jsonPath("$.log_id").value(503));

        Received r = LAST.get();
        assertThat(r.method()).isEqualTo("POST");
        assertThat(r.path()).isEqualTo("/api/ask");
        assertThat(new String(r.body(), StandardCharsets.UTF_8)).isEqualTo(question);
        assertThat(r.header("Authorization")).isEqualTo("Bearer " + TOKEN);
        assertThat(r.header("Content-Type")).startsWith("application/json");
        assertThat(r.header("Content-Length")).isEqualTo(String.valueOf(question.getBytes(StandardCharsets.UTF_8).length));
        assertThat(r.header("Transfer-Encoding")).isNull();
        assertThat(r.header("Cookie")).isNull();
        assertThat(r.header("X-XSRF-TOKEN")).isNull();
        assertThat(r.header("Host")).isEqualTo("127.0.0.1:" + SERVER.getAddress().getPort());

        JsonNode context = r.context();
        assertThat(context.get("id").asString()).isEqualTo("3");
        assertThat(context.get("name").asString()).isEqualTo("담당자 1");
        assertThat(context.get("role").asString()).isEqualTo("member");
        assertThat(context.get("businesses").toString()).isEqualTo("[{\"id\":1,\"name\":\"사업 1\"}]");   // 끈 사업 2 는 빠짐
        assertThat(context.has("allowed_doc_ids")).isFalse();

        // 후보 선택·답 없음도 같은 경로로
        mvc.perform(post("/api/ask/503/select").cookie(loginAs(MEMBER)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"intent_key\":\"k\"}"))
                .andExpect(status().isOk());
        assertThat(LAST.get().path()).isEqualTo("/api/ask/503/select");
        mvc.perform(post("/api/ask/503/no-answer").cookie(loginAs(MEMBER)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        assertThat(LAST.get().path()).isEqualTo("/api/ask/503/no-answer");
    }

    @Test
    @DisplayName("사용자 문맥: 관리자는 끈 사업까지 전체, 리더는 leader")
    void contextByRole() throws Exception {
        mvc.perform(get("/api/admin/knowledge").cookie(loginAs(ADMIN))).andExpect(status().isOk());
        JsonNode admin = LAST.get().context();
        assertThat(admin.get("role").asString()).isEqualTo("admin");
        assertThat(admin.get("businesses").toString())
                .isEqualTo("[{\"id\":1,\"name\":\"사업 1\"},{\"id\":2,\"name\":\"사업 2\"}]");
        assertThat(admin.get("businesses").get(0).get("id").isNumber()).isTrue();   // id 는 숫자 (NLP 담당과 합의)

        mvc.perform(get("/api/examples?business={b}", "사업 1").cookie(loginAs(LEADER))).andExpect(status().isOk());
        Received r = LAST.get();
        assertThat(r.context().get("role").asString()).isEqualTo("leader");
        assertThat(r.path()).isEqualTo("/api/examples");
        assertThat(URLDecoder.decode(r.rawQuery(), StandardCharsets.UTF_8)).isEqualTo("business=사업 1");
    }

    @Test
    @DisplayName("NLP 오류는 상태·본문 그대로 (403 forbidden, 404 not_found)")
    void nlpErrorsPassThrough() throws Exception {
        String forbidden = "{\"error\":{\"code\":\"forbidden\",\"message\":\"접근할 수 없는 사업입니다.\"}}";
        REPLIES.put("GET /api/documents", Reply.json(403, forbidden));
        mvc.perform(get("/api/documents?business={b}", "사업 9").cookie(loginAs(MEMBER)))
                .andExpect(status().isForbidden())
                .andExpect(content().json(forbidden));

        String missing = "{\"error\":{\"code\":\"not_found\",\"message\":\"페이지를 찾을 수 없습니다.\"}}";
        REPLIES.put("GET /api/documents/doc-1/pages/99", Reply.json(404, missing));
        mvc.perform(get("/api/documents/doc-1/pages/99?business={b}", "사업 1").cookie(loginAs(MEMBER)))
                .andExpect(status().isNotFound())
                .andExpect(content().json(missing));
    }

    @Test
    @DisplayName("PDF: Range 를 넘기고 206·Content-Range·Accept-Ranges·Content-Disposition 그대로, 뷰어(iframe)용 SAMEORIGIN")
    void pdfRange() throws Exception {
        byte[] part = "%PDF".getBytes(StandardCharsets.US_ASCII);
        REPLIES.put("GET /api/documents/doc-1/file", new Reply(206, Map.of(
                "Content-Type", "application/pdf",
                "Content-Range", "bytes 0-3/1000",
                "Accept-Ranges", "bytes",
                "Content-Disposition", "inline; filename=\"document.pdf\""), part, 0));

        MvcResult result = mvc.perform(get("/api/documents/doc-1/file?business={b}", "사업 1")
                        .cookie(loginAs(MEMBER)).header("Range", "bytes=0-3"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Range", "bytes 0-3/1000"))
                .andExpect(header().string("Accept-Ranges", "bytes"))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"document.pdf\""))
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
                .andReturn();
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(part);
        assertThat(LAST.get().header("Range")).isEqualTo("bytes=0-3");

        // JSON 응답은 Spring 기본 그대로 (iframe 금지)
        mvc.perform(get("/api/documents?business={b}", "사업 1").cookie(loginAs(MEMBER)))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    @DisplayName("07 관리자 전용: 리더·담당자는 403 이고 NLP 를 부르지 않음, 관리자는 넘김")
    void adminOnly() throws Exception {
        for (String email : List.of(LEADER, MEMBER)) {
            mvc.perform(get("/api/admin/knowledge").cookie(loginAs(email)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            mvc.perform(post("/api/admin/qa").cookie(loginAs(email)).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/jobs/{id}", "0123456789abcdef0123456789abcdef").cookie(loginAs(email)))
                    .andExpect(status().isForbidden());
        }
        assertThat(CALLS.get()).isZero();

        REPLIES.put("POST /api/admin/qa", Reply.json(202, "{\"job_id\":\"0123456789abcdef0123456789abcdef\"}"));
        mvc.perform(post("/api/admin/qa").cookie(loginAs(ADMIN)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"qa_key\":\"QA-01\",\"active\":false}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.job_id").value("0123456789abcdef0123456789abcdef"));
        for (String path : List.of("/api/admin/intents", "/api/admin/examples", "/api/admin/questions/7/resolve")) {
            mvc.perform(post(path).cookie(loginAs(ADMIN)).with(xsrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
            assertThat(LAST.get().path()).isEqualTo(path);
        }
        for (String path : List.of("/api/admin/questions", "/api/admin/jobs/0123456789abcdef0123456789abcdef")) {
            mvc.perform(get(path).cookie(loginAs(ADMIN))).andExpect(status().isOk());
            assertThat(LAST.get().path()).isEqualTo(path);
        }
    }

    @Test
    @DisplayName("기준값: PATCH /api/admin/ask-settings → NLP PATCH /api/admin/settings (Spring 설정 API 와 겹쳐서)")
    void askSettingsMapped() throws Exception {
        String body = "{\"confidence_threshold\":0.7}";
        mvc.perform(patch("/api/admin/ask-settings").cookie(loginAs(ADMIN)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        Received r = LAST.get();
        assertThat(r.method()).isEqualTo("PATCH");
        assertThat(r.path()).isEqualTo("/api/admin/settings");
        assertThat(new String(r.body(), StandardCharsets.UTF_8)).isEqualTo(body);
    }

    @Test
    @DisplayName("문서 업로드: multipart 원본(경계·본문)을 Spring 이 파싱하지 않고 그대로 넘김")
    void uploadRawMultipart() throws Exception {
        String boundary = "test-boundary-1";
        byte[] raw = ("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"title\"\r\n\r\n사내 안내서\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"business\"\r\n\r\n사업 1\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"a.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n%PDF-1.4 test\r\n"
                + "--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        REPLIES.put("POST /api/admin/documents", Reply.json(202, "{\"job_id\":\"0123456789abcdef0123456789abcdef\"}"));

        mvc.perform(post("/api/admin/documents").cookie(loginAs(ADMIN)).with(xsrf())
                        .contentType("multipart/form-data; boundary=" + boundary).content(raw))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.job_id").value("0123456789abcdef0123456789abcdef"));
        Received r = LAST.get();
        assertThat(r.header("Content-Type")).isEqualTo("multipart/form-data; boundary=" + boundary);
        assertThat(r.body()).isEqualTo(raw);
    }

    @Test
    @DisplayName("NLP 401(토큰·문맥 문제)은 로그인 만료로 오해하지 않게 503 NLP_UNAVAILABLE, 응답이 늦으면 504 NLP_TIMEOUT")
    void nlpAuthAndTimeout() throws Exception {
        REPLIES.put("GET /api/examples", Reply.json(401,
                "{\"error\":{\"code\":\"authentication_required\",\"message\":\"인증이 필요합니다.\"}}"));
        mvc.perform(get("/api/examples?business={b}", "사업 1").cookie(loginAs(MEMBER)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("NLP_UNAVAILABLE"))
                .andExpect(jsonPath("$.error.message").value("물어보기 서비스에 연결할 수 없습니다."));

        REPLIES.put("POST /api/ask", new Reply(200, Map.of(), new byte[0], 2000));
        mvc.perform(post("/api/ask").cookie(loginAs(MEMBER)).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error.code").value("NLP_TIMEOUT"))
                .andExpect(jsonPath("$.error.message").value("물어보기 서비스 응답이 늦습니다."));
    }

    @Test
    @DisplayName("Spring 에서 막는 것: 로그인 없음 401, 승인 대기 403, CSRF 없음 403, 목록에 없는 경로 404 (NLP 안 부름)")
    void blockedBeforeNlp() throws Exception {
        mvc.perform(get("/api/examples")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/examples").cookie(loginAs(WAITING)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_PENDING"));
        mvc.perform(post("/api/ask").cookie(loginAs(MEMBER))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/health").cookie(loginAs(ADMIN))).andExpect(status().isNotFound());
        mvc.perform(get("/api/demo/users").cookie(loginAs(ADMIN))).andExpect(status().isNotFound());
        assertThat(CALLS.get()).isZero();
    }
}
