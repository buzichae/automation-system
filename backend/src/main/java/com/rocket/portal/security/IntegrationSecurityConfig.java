package com.rocket.portal.security;

import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.integration.service.ApiCallLogWriter;
import com.rocket.portal.integration.service.ApiClientAuthenticator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;

/**
 * 연동 API(/api/integration/**) 보안 체인. 사람 로그인 체인({@link SecurityConfig})보다 먼저 고른다.
 * <pre>
 * 인증     Authorization: Bearer &lt;서비스 토큰&gt; 만 ({@link ServiceTokenFilter}). 세션 쿠키는 읽지도 만들지도 않음
 *          → 사람 세션으로 연동 API 불가, 반대로 토큰으로 일반 API 를 부르면 사람 체인에서 401 (P05)
 * 실패     토큰 없음·틀림·폐기 401 INVALID_TOKEN (P04)
 * CSRF     없음 (쿠키를 쓰지 않음)
 * 기록     모든 호출을 api_call_log 에 ({@link ApiCallLogFilter})
 * </pre>
 * 허용 사업 검사는 서비스(IntegrationSummaryService)에서 한다.
 */
@Configuration(proxyBeanMethods = false)
public class IntegrationSecurityConfig {

    static final String PATH = "/api/integration/**";

    @Bean
    @Order(1)
    public SecurityFilterChain integrationFilterChain(HttpSecurity http, ApiClientAuthenticator authenticator,
                                                      ApiCallLogWriter logWriter, JsonErrorWriter errorWriter) {
        http
                .securityMatcher(PATH)
                .securityContext(c -> c.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> errorWriter.write(res, ErrorCode.INVALID_TOKEN))
                        .accessDeniedHandler((req, res, ex) -> errorWriter.write(res, ErrorCode.FORBIDDEN)))
                .addFilterBefore(new ApiCallLogFilter(logWriter), SecurityContextHolderFilter.class)
                .addFilterBefore(new ServiceTokenFilter(authenticator), AuthorizationFilter.class)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .anonymous(AbstractHttpConfigurer::disable);
        return http.build();
    }
}
