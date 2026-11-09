package com.rocket.portal.security;

import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.user.entity.UserStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * 로그인한 요청마다 계정 상태를 DB 에서 다시 확인한다.
 * <pre>
 * 1. 로그인 후 최대 유지 시간(12시간)이 지났으면      → 세션 종료, 401 UNAUTHENTICATED (질의응답 41번)
 * 2. 계정이 사라졌으면                               → 세션 종료, 401 UNAUTHENTICATED
 * 3. 비활성(INACTIVE)으로 바뀌었으면                  → 세션 종료, 403 ACCOUNT_INACTIVE (바로 다음 클릭부터, 41번)
 * 4. 승인 대기(PENDING)는 /api/me·로그아웃·로그인만   → 그 외 403 ACCOUNT_PENDING
 * 5. 통과하면 이번 요청의 인증 정보를 {@link CurrentUser} 로 바꾼다 (세션에는 저장하지 않음)
 * </pre>
 * <p>
 * 미사용 만료(4시간)는 세션 저장소(spring-session-jdbc)가 server.servlet.session.timeout 으로 처리한다.
 * Spring Bean 으로 등록하지 않는다 (서블릿 필터로 두 번 등록되지 않게 SecurityConfig 에서 직접 생성).
 */
public class AccountStatusFilter extends OncePerRequestFilter {

    private final CurrentUserLoader loader;
    private final JsonErrorWriter errorWriter;
    private final Clock clock;
    private final Duration sessionMaxAge;

    public AccountStatusFilter(CurrentUserLoader loader, JsonErrorWriter errorWriter, Clock clock, Duration sessionMaxAge) {
        this.loader = loader;
        this.errorWriter = errorWriter;
        this.clock = clock;
        this.sessionMaxAge = sessionMaxAge;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof SessionUser(Long userId, Instant loginAt))) {
            chain.doFilter(request, response);   // 로그인 안 한 요청 → 뒤의 인가 규칙이 401 처리
            return;
        }

        if (loginAt.plus(sessionMaxAge).isBefore(Instant.now(clock))) {
            endSession(request);
            errorWriter.write(response, ErrorCode.UNAUTHENTICATED);
            return;
        }

        Optional<CurrentUser> loaded = loader.load(userId);
        if (loaded.isEmpty()) {
            endSession(request);
            errorWriter.write(response, ErrorCode.UNAUTHENTICATED);
            return;
        }
        CurrentUser user = loaded.get();
        if (user.status() == UserStatus.INACTIVE) {
            endSession(request);
            errorWriter.write(response, ErrorCode.ACCOUNT_INACTIVE);
            return;
        }
        if (user.status() == UserStatus.PENDING && !allowedWhilePending(request)) {
            errorWriter.write(response, ErrorCode.ACCOUNT_PENDING);
            return;
        }

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                user.roles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r.role().name())).distinct().toList()));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }

    /**
     * 승인 대기 계정이 부를 수 있는 API (01-auth.md).
     * TODO(추후 논의): 승인 대기 계정의 /api/me 호출 — 임시안대로 가능
     */
    static boolean allowedWhilePending(HttpServletRequest request) {
        // 접두어(BASE_PATH, 예: /portal)를 뺀 경로
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod();
        return (HttpMethod.GET.matches(method) && "/api/me".equals(path))
                || (HttpMethod.POST.matches(method) && ("/api/auth/logout".equals(path) || "/api/auth/login".equals(path)));
    }

    private static void endSession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }
}
