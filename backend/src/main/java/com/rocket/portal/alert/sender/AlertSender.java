package com.rocket.portal.alert.sender;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 메신저 알림 발송 (질의응답 30번: 이메일 없이 메신저로만). 채널은 ALERT_CHANNEL, 주소는 ALERT_WEBHOOK_URL.
 * <p>
 * 채널 한도보다 긴 글은 줄 단위로 나눠 차례로 보낸다. 하나라도 실패하면 {@link AlertSendException}.
 * 웹훅 주소는 비밀값이라 로그·예외 메시지에 넣지 않는다.
 */
@Slf4j
@Component
public class AlertSender {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private final AlertChannel channel;
    private final String webhookUrl;
    private final RestClient http;

    public AlertSender(@Value("${alert.channel:DISCORD}") String channel,
                       @Value("${alert.webhook-url:}") String webhookUrl) {
        this.channel = AlertChannel.of(channel);
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.strip();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        factory.setReadTimeout(READ_TIMEOUT);
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public AlertChannel channel() {
        return channel;
    }

    /** 웹훅 주소가 설정되어 있는지 (값은 밖으로 주지 않는다) */
    public boolean isConfigured() {
        return !webhookUrl.isEmpty();
    }

    /** 글을 보낸다. 길면 나눠서 여러 번. 주소가 없거나 하나라도 실패하면 예외 */
    public void send(String text) {
        if (!isConfigured()) {
            throw new AlertSendException("알림 웹훅 주소가 설정되지 않았습니다.");
        }
        for (String part : split(text, channel.maxLength())) {
            try {
                http.post().uri(webhookUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(channel.payload(part))
                        .retrieve()
                        .toBodilessEntity();
            } catch (RestClientResponseException e) {
                log.warn("알림 발송 실패: 채널 {} 응답 {}", channel, e.getStatusCode().value());
                throw new AlertSendException("메신저가 알림을 받지 않았습니다. (응답 " + e.getStatusCode().value() + ")", e);
            } catch (RestClientException e) {
                log.warn("알림 발송 실패: 채널 {} 연결 오류 {}", channel, e.getClass().getSimpleName());
                throw new AlertSendException("메신저에 연결하지 못했습니다.", e);
            }
        }
    }

    /** 한도 안에서 줄 단위로 나눈다. 한 줄이 한도보다 길면 그 줄을 잘라 나눈다 */
    static List<String> split(String text, int max) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            while (line.length() > max) {
                flush(parts, current);
                parts.add(line.substring(0, max));
                line = line.substring(max);
            }
            int extra = current.isEmpty() ? line.length() : line.length() + 1;
            if (current.length() + extra > max) {
                flush(parts, current);
            }
            if (!current.isEmpty()) {
                current.append('\n');
            }
            current.append(line);
        }
        flush(parts, current);
        return parts.isEmpty() ? List.of("") : parts;
    }

    private static void flush(List<String> parts, StringBuilder current) {
        if (!current.isEmpty()) {
            parts.add(current.toString());
            current.setLength(0);
        }
    }
}
