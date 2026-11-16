package com.rocket.portal.master.service;

import com.rocket.portal.master.service.SpecialDayClient.SpecialDayException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 특일 정보 API 응답 읽기와 서비스 키 인코딩 (Spring 없이, 가짜 서버) */
class SpecialDayClientTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer server;
    private final AtomicReference<String> rawQuery = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String body = "";
    private boolean stopped;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/getRestDeInfo", exchange -> {
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (!stopped) {
            server.stop(0);
        }
    }

    private SpecialDayClient client(String key) {
        return new SpecialDayClient("http://127.0.0.1:" + server.getAddress().getPort() + "/getRestDeInfo", key, JSON);
    }

    private static String ok(String items) {
        return """
                {"response":{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."},
                 "body":{"items":%s,"numOfRows":100,"pageNo":1,"totalCount":0}}}""".formatted(items);
    }

    @Test
    @DisplayName("배열: 쉬는 날(isHoliday=Y)만, 그해만, 같은 날은 처음 이름, 빈 이름은 「공휴일」")
    void parseArray() {
        Map<LocalDate, String> days = client("k").parse(2026, ok("""
                {"item":[
                  {"locdate":20260101,"dateName":"1월1일","isHoliday":"Y"},
                  {"locdate":20260301,"dateName":"삼일절","isHoliday":"Y"},
                  {"locdate":20260301,"dateName":"다른 이름","isHoliday":"Y"},
                  {"locdate":20260302,"dateName":" 대체공휴일 ","isHoliday":"Y"},
                  {"locdate":20260308,"dateName":"기념일","isHoliday":"N"},
                  {"locdate":20260505,"dateName":"","isHoliday":"Y"},
                  {"locdate":20270101,"dateName":"다음 해","isHoliday":"Y"}
                ]}"""));
        assertThat(days).containsExactly(
                Map.entry(LocalDate.of(2026, 1, 1), "1월1일"),
                Map.entry(LocalDate.of(2026, 3, 1), "삼일절"),
                Map.entry(LocalDate.of(2026, 3, 2), "대체공휴일"),
                Map.entry(LocalDate.of(2026, 5, 5), "공휴일"));
    }

    @Test
    @DisplayName("항목이 하나면 item 이 객체, 없으면 items 가 빈 문자열")
    void parseSingleAndEmpty() {
        assertThat(client("k").parse(2026, ok("{\"item\":{\"locdate\":\"20261225\",\"dateName\":\"기독탄신일\",\"isHoliday\":\"Y\"}}")))
                .containsExactly(Map.entry(LocalDate.of(2026, 12, 25), "기독탄신일"));
        assertThat(client("k").parse(2027, ok("\"\""))).isEmpty();
    }

    @Test
    @DisplayName("읽을 수 없는 응답(XML 오류)·거부 코드·틀린 날짜는 실패")
    void parseErrors() {
        SpecialDayClient c = client("k");
        assertThatThrownBy(() -> c.parse(2026, "<OpenAPI_ServiceResponse><cmmMsgHeader><returnReasonCode>30</returnReasonCode>"
                + "</cmmMsgHeader></OpenAPI_ServiceResponse>"))
                .isInstanceOf(SpecialDayException.class)
                .hasMessage("공휴일 API 응답을 읽을 수 없습니다. 서비스 키를 확인해 주세요.");
        assertThatThrownBy(() -> c.parse(2026, "{\"response\":{\"header\":{\"resultCode\":\"22\",\"resultMsg\":\"LIMITED NUMBER OF SERVICE REQUESTS EXCEEDS ERROR.\"}}}"))
                .isInstanceOf(SpecialDayException.class)
                .hasMessage("공휴일 API 가 요청을 거부했습니다. (22 LIMITED NUMBER OF SERVICE REQUESTS EXCEEDS ERROR.)");
        assertThatThrownBy(() -> c.parse(2026, ok("{\"item\":{\"locdate\":\"2026-12-25\",\"dateName\":\"x\",\"isHoliday\":\"Y\"}}")))
                .isInstanceOf(SpecialDayException.class)
                .hasMessage("공휴일 API 응답의 날짜를 읽을 수 없습니다.");
    }

    @Test
    @DisplayName("디코딩 키는 인코딩해서, 인코딩 키(%xx)는 그대로 보낸다 (두 번 인코딩 안 함)")
    void keyEncoding() {
        body = ok("\"\"");
        client("ab+c/d==").holidays(2026);
        assertThat(rawQuery.get())
                .isEqualTo("serviceKey=ab%2Bc%2Fd%3D%3D&solYear=2026&numOfRows=100&pageNo=1&_type=json");

        client("ab%2Bc%2Fd%3D%3D").holidays(2027);
        assertThat(rawQuery.get()).startsWith("serviceKey=ab%2Bc%2Fd%3D%3D&solYear=2027&");
    }

    @Test
    @DisplayName("키 없음·오류 응답은 실패, 메시지에 키가 들어가지 않는다")
    void httpErrors() {
        assertThatThrownBy(() -> client(" ").holidays(2026))
                .isInstanceOf(SpecialDayException.class)
                .hasMessage("공휴일 API 키가 설정되지 않았습니다.");
        assertThat(client(" ").isConfigured()).isFalse();

        status = 500;
        body = "secret-key 가 들어간 오류";
        assertThatThrownBy(() -> client("secret-key").holidays(2026))
                .isInstanceOf(SpecialDayException.class)
                .hasMessage("공휴일 API 가 오류를 응답했습니다. (응답 500)");

        server.stop(0);
        stopped = true;
        assertThatThrownBy(() -> client("secret-key").holidays(2026))
                .isInstanceOf(SpecialDayException.class)
                .hasMessage("공휴일 API 에 연결하지 못했습니다.");
    }
}
