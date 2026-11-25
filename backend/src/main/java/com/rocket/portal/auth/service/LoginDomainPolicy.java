package com.rocket.portal.auth.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 로그인 허용 도메인 (setting.allowed_login_domains, 관리자 설정).
 * Setting 엔티티가 있지만 JSONB 배열에서 도메인만 소문자로 꺼내면 돼서 SQL 로 읽는다.
 */
@Component
@RequiredArgsConstructor
public class LoginDomainPolicy {

    private final JdbcClient jdbc;

    /**
     * 허용 도메인 밖의 이메일이면 true.
     * 명세서에 없어 정함: 허용 도메인이 비어 있으면 제한 없음으로 둔다 (설정 전 개발 환경용)
     */
    public boolean isBlocked(String email) {
        // setting 은 단일 행
        List<String> domains = jdbc.sql("""
                SELECT lower(d) FROM setting s, jsonb_array_elements_text(s.allowed_login_domains) AS d""")
                .query(String.class).list();
        if (domains.isEmpty()) {
            return false;
        }
        String domain = email.substring(email.lastIndexOf('@') + 1);
        return !domains.contains(domain);
    }
}
