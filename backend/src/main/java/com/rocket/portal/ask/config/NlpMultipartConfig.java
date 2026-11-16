package com.rocket.portal.ask.config;

import com.rocket.portal.ask.service.NlpProxyService;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;
import org.springframework.web.servlet.DispatcherServlet;

/**
 * 문서 업로드(POST /api/admin/documents)는 multipart 원본을 NLP 에 그대로 넘긴다 (07: 「Spring은 multipart를 그대로 넘깁니다」).
 * Spring 이 먼저 파싱하면 요청 본문이 소비되므로 그 경로만 multipart 로 보지 않는다. 다른 업로드(CSV·설정 가져오기)는 그대로.
 * (Spring Boot 의 기본 multipartResolver 대신 쓰인다. 크기 한도 spring.servlet.multipart.* 는 그대로 적용)
 */
@Configuration(proxyBeanMethods = false)
public class NlpMultipartConfig {

    @Bean(name = DispatcherServlet.MULTIPART_RESOLVER_BEAN_NAME)
    public StandardServletMultipartResolver multipartResolver() {
        return new StandardServletMultipartResolver() {
            @Override
            public boolean isMultipart(@NonNull HttpServletRequest request) {
                return super.isMultipart(request) && !isRawUpload(request);
            }
        };
    }

    static boolean isRawUpload(HttpServletRequest request) {
        return "POST".equalsIgnoreCase(request.getMethod())
                && NlpProxyService.RAW_UPLOAD_PATH.equals(NlpProxyService.pathOf(request));
    }
}
