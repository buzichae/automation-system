package com.rocket.portal.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 요청마다 CSRF 토큰을 꺼내서 XSRF-TOKEN 쿠키가 항상 내려가게 한다.
 * Spring Security 는 토큰을 실제로 쓸 때까지 만들지 않으므로, 프론트가 첫 POST(로그인) 전에
 * 아무 GET(예: /api/me) 한 번으로 쿠키를 받을 수 있게 하려는 것.
 * Spring Bean 으로 등록하지 않는다 (SecurityConfig 에서 직접 생성).
 */
public class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken();
        }
        chain.doFilter(request, response);
    }
}
