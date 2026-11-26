package com.rocket.portal.security;

import com.rocket.portal.auth.AuthProperties;
import com.rocket.portal.common.exception.ErrorCode;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter.XFrameOptionsMode;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.time.Clock;

/**
 * 사람 로그인 = 서버 세션(DB) + 세션 쿠키. JWT·Authorization 헤더 방식은 쓰지 않는다 (CLAUDE.md 「결정됨」).
 * <pre>
 * 인증 없이 가능   POST /api/auth/login
 * 연동 API         /api/integration/** — 서비스 토큰 전용 체인 {@link IntegrationSecurityConfig} 가 먼저 받음
 * 그 외 /api/**    로그인 필요. 승인 대기·비활성 판정은 {@link AccountStatusFilter}
 * CSRF             XSRF-TOKEN 쿠키 → 상태 변경 요청에 X-XSRF-TOKEN 헤더 (프론트 전달 필요). 연동 API 는 제외
 * 오류 응답        401 UNAUTHENTICATED / 403 FORBIDDEN 을 명세서 공통 형식으로
 * iframe           기본 X-Frame-Options DENY, PDF 원본(GET /api/documents/{id}/file)만 사이트 안 뷰어용 SAMEORIGIN (04)
 * </pre>
 * <p>
 * 역할별 접근(담당자·리더·관리자)과 범위(조직 단위·영역)는 URL 이 아니라 서비스 계층에서 검사한다
 * → {@link RolePolicy}, {@link TaskScopePolicy}
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfig {

    /** 사이트 안 PDF 뷰어(iframe)에서 여는 경로 (04 GET /api/documents/{id}/file) */
    private static final RequestMatcher PDF_VIEWER =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/documents/*/file");

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityContextRepository contextRepository,
                                                   CurrentUserLoader loader,
                                                   JsonErrorWriter errorWriter,
                                                   AuthProperties authProperties,
                                                   Clock clock) {
        http
                .securityContext(c -> c.securityContextRepository(contextRepository))
                .csrf(CsrfConfigurer::spa)
                .headers(h -> h
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::disable)
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(PDF_VIEWER,
                                new XFrameOptionsHeaderWriter(XFrameOptionsMode.SAMEORIGIN)))
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(new NegatedRequestMatcher(PDF_VIEWER),
                                new XFrameOptionsHeaderWriter(XFrameOptionsMode.DENY))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        // 연동 API 는 IntegrationSecurityConfig 체인이 먼저 받아 여기 올 일이 없다 (와도 거부)
                        .requestMatchers("/api/integration/**").denyAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> errorWriter.write(res, ErrorCode.UNAUTHENTICATED))
                        .accessDeniedHandler((req, res, ex) -> {
                            if (ex instanceof CsrfException) {
                                errorWriter.write(res, ErrorCode.FORBIDDEN, "보안 토큰(XSRF-TOKEN)이 없거나 맞지 않습니다.");
                            } else {
                                errorWriter.write(res, ErrorCode.FORBIDDEN);
                            }
                        }))
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                .addFilterBefore(new AccountStatusFilter(loader, errorWriter, clock, authProperties.sessionMaxAge()),
                        AuthorizationFilter.class)
                // 로그인·로그아웃은 AuthController 에서 직접 처리 (JSON API)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable);
        return http.build();
    }
}
