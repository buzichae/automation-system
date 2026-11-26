package com.rocket.portal.auth.service;

/**
 * 「이 사람이 이 이메일의 주인이 맞는지」만 확인하는 부분.
 * 로그인 방식이 바뀌어도 이 인터페이스의 구현만 갈아 끼우고, 계정 상태·세션·권한 처리({@link AuthService})는 그대로 둔다.
 * <p>
 * - 지금: {@link TestAuthProvider} (AUTH_MODE=test, 이메일 + 공통 시험 비밀번호)
 * - 나중: 운영 측이 Google 로그인 구현을 붙인다 (질의응답 40번)
 */
public interface AuthProvider {

    /**
     * @param email    소문자로 정리된 이메일
     * @param password 입력한 비밀번호
     * @return 확인된 사람
     * @throws com.rocket.portal.common.exception.BusinessException 확인 실패 (401 INVALID_CREDENTIALS)
     */
    VerifiedIdentity verify(String email, String password);

    /**
     * @param email       확인된 이메일 (소문자)
     * @param displayName 로그인 방식이 알려 준 이름. 시험용 로그인은 없음(null)
     */
    record VerifiedIdentity(String email, String displayName) {
    }
}
