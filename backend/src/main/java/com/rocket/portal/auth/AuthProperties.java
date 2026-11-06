package com.rocket.portal.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 로그인 설정 (application.yaml 의 auth.*, 값은 환경변수).
 *
 * @param mode          로그인 방식. 해커톤은 test(시험용 로그인)만. 운영 측이 나중에 Google 로그인을 붙인다 (질의응답 40번)
 * @param testPassword  시험용 로그인 공통 비밀번호 (TEST_LOGIN_PASSWORD). 비어 있으면 모든 로그인을 거부
 * @param sessionMaxAge 로그인 최대 유지 시간. 계속 사용해도 이 시간이 지나면 다시 로그인 (질의응답 41번: 12시간)
 */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(String mode, String testPassword, Duration sessionMaxAge) {

    public static final String MODE_TEST = "test";

    public AuthProperties {
        sessionMaxAge = sessionMaxAge == null ? Duration.ofHours(12) : sessionMaxAge;
    }
}
