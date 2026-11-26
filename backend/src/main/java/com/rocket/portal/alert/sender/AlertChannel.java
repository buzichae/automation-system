package com.rocket.portal.alert.sender;

import java.util.Locale;
import java.util.Map;

/**
 * 알림 채널 (질의응답 30번: 해커톤은 디스코드, 최종 운영은 슬랙). 채널마다 웹훅 본문 모양과 한 번에 보낼 수 있는 길이가 다르다.
 * 채널은 환경변수 ALERT_CHANNEL 로 정한다.
 */
public enum AlertChannel {

    /** 디스코드 웹훅: {"content": "..."}, 2000자까지 */
    DISCORD(2000) {
        @Override
        Map<String, Object> payload(String text) {
            return Map.of("content", text);
        }
    },
    /** 슬랙 수신 웹훅: {"text": "..."}. 한 메시지 40000자까지지만 읽기 쉽게 나눠 보낸다 */
    SLACK(4000) {
        @Override
        Map<String, Object> payload(String text) {
            return Map.of("text", text);
        }
    };

    private final int maxLength;

    AlertChannel(int maxLength) {
        this.maxLength = maxLength;
    }

    public int maxLength() {
        return maxLength;
    }

    abstract Map<String, Object> payload(String text);

    /** 설정값(대소문자 무시) → 채널. 모르는 값이면 앱이 뜨지 않게 예외 */
    public static AlertChannel of(String value) {
        try {
            return valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("ALERT_CHANNEL 은 DISCORD 또는 SLACK 이어야 합니다: " + value, e);
        }
    }
}
