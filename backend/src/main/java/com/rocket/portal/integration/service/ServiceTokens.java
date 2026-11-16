package com.rocket.portal.integration.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 서비스 토큰 만들기·해시. 원문은 발급 응답에서 한 번만 보여 주고 DB 에는 해시·앞자리만 (CLAUDE.md 인증/보안).
 * <p>
 * 원문 = "axk_" + 무작위 32바이트(base64url). 무작위 값이 충분히 길어 느린 해시(bcrypt) 없이 SHA-256 으로 찾는다
 * (api_client.token_hash 유니크 인덱스로 바로 조회).
 */
public final class ServiceTokens {

    static final String PREFIX = "axk_";
    /** api_client.token_prefix VARCHAR(12) */
    static final int SHOWN_PREFIX_LENGTH = 12;
    private static final int RANDOM_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private ServiceTokens() {
    }

    public static String generate() {
        byte[] bytes = new byte[RANDOM_BYTES];
        RANDOM.nextBytes(bytes);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 목록에서 어떤 토큰인지 알아보는 앞자리 (예: axk_9f2cAb1x) */
    public static String shownPrefix(String token) {
        return token.substring(0, Math.min(SHOWN_PREFIX_LENGTH, token.length()));
    }

    /** SHA-256 16진수 64자 */
    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다.", e);
        }
    }
}
