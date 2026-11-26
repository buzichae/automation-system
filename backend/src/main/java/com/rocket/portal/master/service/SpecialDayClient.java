package com.rocket.portal.master.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.Serial;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 공공데이터포털 특일 정보 API (한국천문연구원 SpcdeInfoService getRestDeInfo, 국경일·공휴일).
 * 한 해의 쉬는 날(isHoliday=Y, 대체공휴일·임시공휴일 포함)을 날짜 → 이름으로 돌려준다.
 * <p>
 * 서비스 키는 HOLIDAY_API_KEY (운영 측 발급, 질의응답 추가 답변). 키는 로그·응답·예외 메시지에 남기지 않는다.
 * 공공데이터포털이 주는 「인코딩」 키(%가 들어 있음)와 「디코딩」 키 모두 받는다.
 */
@Slf4j
@Component
public class SpecialDayClient {

    static final String DEFAULT_URL =
            "https://apis.data.go.kr/B090041/openapi/service/SpcdeInfoService/getRestDeInfo";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);
    /** 한 해 공휴일은 20개 남짓이라 한 번에 받는다 */
    private static final int ROWS = 100;
    private static final DateTimeFormatter LOCDATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int MAX_NAME_LENGTH = 100;

    private final String url;
    private final String apiKey;
    private final RestClient http;
    private final JsonMapper json;

    public SpecialDayClient(@Value("${holiday.api-url:" + DEFAULT_URL + "}") String url,
                            @Value("${holiday.api-key:}") String apiKey, JsonMapper json) {
        this.url = url == null || url.isBlank() ? DEFAULT_URL : url.strip();
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.json = json;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    /** 키가 설정되어 있는지 (값은 밖으로 주지 않는다) */
    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    /** 실패 이유 (사람이 읽는 문장, 키·주소 없음) */
    public static class SpecialDayException extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        public SpecialDayException(String message) {
            super(message);
        }
    }

    /**
     * 그해 쉬는 날. 아직 발표 전인 해는 빈 목록일 수 있다.
     *
     * @throws SpecialDayException 키 없음·연결 실패·오류 응답·읽을 수 없는 응답
     */
    public Map<LocalDate, String> holidays(int year) {
        if (!isConfigured()) {
            throw new SpecialDayException("공휴일 API 키가 설정되지 않았습니다.");
        }
        String body;
        try {
            // 응답에 charset 이 없으면 ISO-8859-1 로 읽혀 한글이 깨지므로 바이트로 받아 UTF-8 로 읽는다
            byte[] bytes = http.get().uri(uri(year)).retrieve().body(byte[].class);
            body = bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
        } catch (RestClientResponseException e) {
            log.warn("공휴일 API 오류 응답: {}년 응답 {}", year, e.getStatusCode().value());
            throw new SpecialDayException("공휴일 API 가 오류를 응답했습니다. (응답 " + e.getStatusCode().value() + ")");
        } catch (RestClientException e) {
            log.warn("공휴일 API 연결 실패: {}년 {}", year, e.getClass().getSimpleName());
            throw new SpecialDayException("공휴일 API 에 연결하지 못했습니다.");
        }
        return parse(year, body);
    }

    /** 키는 이미 인코딩된 값(%xx)이면 그대로, 아니면 인코딩한다. URI 로 넘겨 다시 인코딩되지 않게 한다 */
    private URI uri(int year) {
        String key = apiKey.contains("%") ? apiKey : URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        return URI.create(url + "?serviceKey=" + key + "&solYear=" + year
                + "&numOfRows=" + ROWS + "&pageNo=1&_type=json");
    }

    /**
     * <pre>
     * { "response": { "header": { "resultCode": "00", ... },
     *                 "body": { "items": { "item": [ { "locdate": 20260101, "dateName": "1월1일", "isHoliday": "Y" } ] },
     *                           "totalCount": 18 } } }
     * </pre>
     * 항목이 하나면 item 이 배열이 아니라 객체, 없으면 items 가 빈 문자열로 온다.
     * 키가 틀리면 _type=json 이어도 XML 오류가 와서 읽을 수 없는 응답으로 본다.
     */
    Map<LocalDate, String> parse(int year, String body) {
        JsonNode root;
        try {
            root = body == null ? null : json.readTree(body);
        } catch (JacksonException e) {
            root = null;
        }
        JsonNode response = root == null ? null : root.get("response");
        if (response == null || !response.isObject()) {
            throw new SpecialDayException("공휴일 API 응답을 읽을 수 없습니다. 서비스 키를 확인해 주세요.");
        }
        String code = text(response.path("header").get("resultCode"));
        if (!"00".equals(code) && !"0000".equals(code)) {
            String msg = text(response.path("header").get("resultMsg"));
            throw new SpecialDayException("공휴일 API 가 요청을 거부했습니다. ("
                    + (code == null ? "코드 없음" : code) + (msg == null ? "" : " " + cut(msg, 100)) + ")");
        }
        Map<LocalDate, String> result = new LinkedHashMap<>();
        for (JsonNode item : items(response.path("body").get("items"))) {
            if (!"Y".equalsIgnoreCase(text(item.get("isHoliday")))) {
                continue;
            }
            LocalDate date;
            try {
                date = LocalDate.parse(text(item.get("locdate")), LOCDATE);
            } catch (DateTimeParseException | NullPointerException e) {
                throw new SpecialDayException("공휴일 API 응답의 날짜를 읽을 수 없습니다.");
            }
            if (date.getYear() != year) {
                continue;
            }
            String name = text(item.get("dateName"));
            // 같은 날 두 이름이면 처음 것 (HolidayService 와 같은 규칙)
            result.putIfAbsent(date, name == null || name.isBlank() ? "공휴일" : cut(name.strip(), MAX_NAME_LENGTH));
        }
        return result;
    }

    private static List<JsonNode> items(JsonNode items) {
        List<JsonNode> list = new ArrayList<>();
        JsonNode item = items == null || !items.isObject() ? null : items.get("item");
        if (item == null) {
            return list;
        }
        if (item.isArray()) {
            item.forEach(list::add);
        } else if (item.isObject()) {
            list.add(item);
        }
        return list;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        return node.isValueNode() ? node.asString() : null;
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
