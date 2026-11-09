package com.rocket.portal.auth.service;

import com.rocket.portal.auth.AuthProperties;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 시험용 로그인: 이메일 + 팀 공통 비밀번호(TEST_LOGIN_PASSWORD). AUTH_MODE=test 일 때만 켜진다.
 * 비밀번호가 설정되지 않았으면 모든 로그인을 거부한다 (빈 비밀번호로 열리지 않게).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "auth", name = "mode", havingValue = AuthProperties.MODE_TEST)
public class TestAuthProvider implements AuthProvider {

    private final AuthProperties properties;

    @Override
    public VerifiedIdentity verify(String email, String password) {
        String expected = properties.testPassword();
        if (expected == null || expected.isBlank()) {
            log.warn("TEST_LOGIN_PASSWORD 가 비어 있어 시험용 로그인을 거부했습니다");
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        // 응답 시간으로 비밀번호를 추측하지 못하게 고정 시간 비교
        boolean matches = password != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), password.getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        return new VerifiedIdentity(email, null);
    }
}
