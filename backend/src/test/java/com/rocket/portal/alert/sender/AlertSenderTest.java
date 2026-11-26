package com.rocket.portal.alert.sender;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 메신저 발송기 (Spring 없이, 가짜 웹훅 서버로) */
class AlertSenderTest {

    private HttpServer server;
    private final List<String> received = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", exchange -> {
            received.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
    }

    @Test
    @DisplayName("채널 이름은 대소문자 무시, 모르는 채널이면 앱이 뜨지 않게 예외")
    void channel() {
        assertThat(new AlertSender("slack", url()).channel()).isEqualTo(AlertChannel.SLACK);
        assertThat(new AlertSender(" Discord ", url()).channel()).isEqualTo(AlertChannel.DISCORD);
        assertThatThrownBy(() -> new AlertSender("email", url())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("웹훅 주소가 없으면 설정 안 됨, 보내면 예외")
    void notConfigured() {
        AlertSender sender = new AlertSender("DISCORD", " ");
        assertThat(sender.isConfigured()).isFalse();
        assertThatThrownBy(() -> sender.send("안녕"))
                .isInstanceOf(AlertSendException.class)
                .hasMessage("알림 웹훅 주소가 설정되지 않았습니다.");
    }

    @Test
    @DisplayName("슬랙은 text, 디스코드는 content 로 보낸다")
    void payload() {
        new AlertSender("SLACK", url()).send("슬랙 알림");
        new AlertSender("DISCORD", url()).send("디스코드 알림");
        assertThat(received).containsExactly("{\"text\":\"슬랙 알림\"}", "{\"content\":\"디스코드 알림\"}");
    }

    @Test
    @DisplayName("디스코드 한도(2000자)보다 길면 줄 단위로 나눠 여러 번 보낸다")
    void longMessageSplit() {
        String line = "가".repeat(900);
        new AlertSender("DISCORD", url()).send(line + "\n" + line + "\n" + line);
        assertThat(received).hasSize(2);
    }

    @Test
    @DisplayName("연결이 안 되면 예외 메시지에 주소를 넣지 않는다")
    void connectionFailed() {
        String dead = url();
        server.stop(0);
        assertThatThrownBy(() -> new AlertSender("DISCORD", dead).send("안녕"))
                .isInstanceOf(AlertSendException.class)
                .hasMessage("메신저에 연결하지 못했습니다.");
    }

    @Test
    @DisplayName("나누기: 한도 안이면 그대로, 줄 단위로 채우고, 한 줄이 너무 길면 자른다")
    void split() {
        assertThat(AlertSender.split("a\nb", 10)).containsExactly("a\nb");
        assertThat(AlertSender.split("aaaa\nbbbb\ncc", 9)).containsExactly("aaaa\nbbbb", "cc");
        assertThat(AlertSender.split("abcdefghij", 4)).containsExactly("abcd", "efgh", "ij");
        assertThat(AlertSender.split("", 4)).containsExactly("");
    }
}
