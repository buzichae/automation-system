package com.rocket.portal.security;

import com.rocket.portal.integration.service.ApiClientAuthenticator;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 연동 API(/api/integration/**) 전용: Authorization: Bearer &lt;서비스 토큰&gt; 으로 인증한다.
 * 토큰이 없거나 틀리거나 폐기됐으면 인증하지 않고 넘겨 401 INVALID_TOKEN ({@link IntegrationSecurityConfig}).
 * 빈으로 등록하지 않는다 (서블릿 필터로 자동 등록되면 모든 요청에 걸림).
 */
@RequiredArgsConstructor
public class ServiceTokenFilter extends OncePerRequestFilter {

    /** 인증한 토큰 ID 를 호출 기록 필터에 넘기는 요청 속성 */
    static final String CLIENT_ID_ATTRIBUTE = ServiceTokenFilter.class.getName() + ".clientId";
    private static final String BEARER = "Bearer ";

    private final ApiClientAuthenticator authenticator;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            authenticator.authenticate(header.substring(BEARER.length()).strip()).ifPresent(client -> {
                var auth = UsernamePasswordAuthenticationToken.authenticated(client, null,
                        List.of(new SimpleGrantedAuthority("SERVICE_TOKEN")));
                SecurityContextHolder.getContext().setAuthentication(auth);
                request.setAttribute(CLIENT_ID_ATTRIBUTE, client.id());
            });
        }
        chain.doFilter(request, response);
    }
}
