package com.rocket.portal.auth.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 로그인 허용 도메인 (setting.allowed_login_domains, 관리자 설정).
 * TODO(설정 API): Setting 엔티티를 만들 때 JPA 로 바꾼다. 지금은 JSONB 배열 하나만 읽으면 돼서 SQL 로 읽음
 */
@Component
@RequiredArgsConstructor
public class LoginDomainPolicy {

    private final JdbcClient jdbc;

    /**
     * TODO(확인 필요): 허용 도메인이 비어 있으면 제한 없음으로 둔다 (설정 전 개발 환경용)
     */
    public boolean isAllowed(String email) {
        // setting 은 단일 행
        List<String> domains = jdbc.sql("""
                SELECT lower(d) FROM setting s, jsonb_array_elements_text(s.allowed_login_domains) AS d""")
                .query(String.class).list();
        if (domains.isEmpty()) {
            return true;
        }
        String domain = email.substring(email.lastIndexOf('@') + 1);
        return domains.contains(domain);
    }
}
