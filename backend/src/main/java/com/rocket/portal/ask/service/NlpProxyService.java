package com.rocket.portal.ask.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 물어보기·문서 NLP 프록시 (명세서 v4 README 「물어보기 연결 (NLP 프록시)」, 04·07).
 * <pre>
 * 브라우저 --(세션 쿠키·CSRF)--> Spring --(서비스 토큰 + 사용자 문맥)--> NLP (내부 네트워크)
 * </pre>
 * <ol>
 *   <li>로그인·승인은 보안 필터가, 관리자 전용(07)은 여기서 확인</li>
 *   <li>같은 경로·쿼리·본문을 NLP 로 넘긴다. 예외: PATCH /api/admin/ask-settings → NLP /api/admin/settings</li>
 *   <li>헤더는 새로 만든다: {@code Authorization: Bearer <NLP_SERVICE_TOKEN>}, {@code X-Portal-Context},
 *       본문이 있으면 Content-Type, 파일 조회면 Range. 브라우저가 보낸 같은 이름 헤더·쿠키는 넘기지 않는다</li>
 *   <li>NLP 응답(상태·본문, PDF 면 Range·Content-Range·206)을 메모리에 모으지 않고 그대로 흘려보낸다
 *       (NLP 오류 형식 {@code {"error":{"code","message"}}} 도 그대로, NLP 담당 확인)</li>
 *   <li>연결 안 됨 503 NLP_UNAVAILABLE, 응답이 늦음 504 NLP_TIMEOUT</li>
 * </ol>
 * 본문은 Content-Length 로 보낸다 (NLP 가 chunked 요청을 거부). 질문 원문은 로그에 남기지 않는다.
 */
@Slf4j
@Service
public class NlpProxyService {

    /** NLP 가 원본 multipart 를 직접 읽는 업로드 경로 (Spring 이 먼저 파싱하지 않게 {@code NlpMultipartConfig}) */
    public static final String RAW_UPLOAD_PATH = "/api/admin/documents";
    /** spring.servlet.multipart.max-request-size 와 같게. 실제 PDF 한도는 NLP 의 16MB (413 too_large) */
    static final long MAX_BODY = 21L * 1024 * 1024;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    /** NLP 응답에서 브라우저로 넘기는 헤더 */
    private static final List<String> RESPONSE_HEADERS =
            List.of("Content-Type", "Content-Range", "Accept-Ranges", "Content-Disposition", "Cache-Control");
    private static final Set<String> BODY_METHODS = Set.of("POST", "PATCH");

    private final String baseUrl;
    private final String token;
    private final Duration timeout;
    private final PortalContextFactory contexts;
    private final HttpClient http;

    public NlpProxyService(@Value("${nlp.url:}") String baseUrl,
                           @Value("${nlp.service-token:}") String token,
                           @Value("${nlp.timeout:30s}") Duration timeout,
                           PortalContextFactory contexts) {
        String url = baseUrl == null ? "" : baseUrl.strip();
        this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.token = token == null ? "" : token.strip();
        this.timeout = timeout;
        this.contexts = contexts;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** 주소와 토큰이 모두 있는지 (값은 밖으로 주지 않는다) */
    public boolean isConfigured() {
        return !baseUrl.isEmpty() && !token.isEmpty();
    }

    /** 요청 경로 (context-path 뺀, 인코딩 그대로) */
    public static String pathOf(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    /**
     * NLP 로 넘기고 응답을 그대로 쓴다.
     *
     * @param target    NLP 경로 (보통 요청 경로 그대로)
     * @param adminOnly 07 관리자 전용 API 인지 (아니면 403 FORBIDDEN)
     */
    public void forward(HttpServletRequest request, HttpServletResponse response, CurrentUser user,
                        String target, boolean adminOnly) throws IOException {
        if (adminOnly) {
            RolePolicy.requireAdmin(user);
        }
        if (!isConfigured()) {
            log.warn("NLP 주소(AI_SERVER_URL) 또는 토큰(NLP_SERVICE_TOKEN)이 설정되지 않았습니다.");
            throw new BusinessException(ErrorCode.NLP_UNAVAILABLE);
        }
        String method = request.getMethod().toUpperCase(Locale.ROOT);
        String query = request.getQueryString();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + target + (query == null ? "" : "?" + query)))
                .timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .header("X-Portal-Context", contexts.encode(user));
        if (BODY_METHODS.contains(method)) {
            byte[] body = readBody(request);
            if (request.getContentType() != null) {
                builder.header("Content-Type", request.getContentType());
            }
            builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            String range = request.getHeader("Range");
            if (range != null) {
                builder.header("Range", range);
            }
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        HttpResponse<InputStream> nlp = send(builder.build(), method, target);
        try (InputStream body = nlp.body()) {
            if (nlp.statusCode() == HttpServletResponse.SC_UNAUTHORIZED) {
                // NLP 401 은 사용자 로그인이 아니라 서버 간 토큰·문맥 문제 → 브라우저가 로그인 만료로 오해하지 않게
                // TODO(추후 논의): 명세서는 NLP 응답을 그대로 넘기라고 하지만 401 만 503 으로 바꿈
                log.warn("NLP 인증 실패: {} {} (NLP_SERVICE_TOKEN 이 NLP 와 같은지 확인)", method, target);
                throw new BusinessException(ErrorCode.NLP_UNAVAILABLE);
            }
            write(nlp, body, response);
        }
    }

    private static byte[] readBody(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_BODY) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        }
        byte[] body = request.getInputStream().readNBytes((int) MAX_BODY + 1);
        if (body.length > MAX_BODY) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        }
        return body;
    }

    private HttpResponse<InputStream> send(HttpRequest request, String method, String target) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpConnectTimeoutException e) {
            log.warn("NLP 연결 시간 초과: {} {}", method, target);
            throw new BusinessException(ErrorCode.NLP_UNAVAILABLE);
        } catch (HttpTimeoutException e) {
            log.warn("NLP 응답 시간 초과: {} {}", method, target);
            throw new BusinessException(ErrorCode.NLP_TIMEOUT);
        } catch (IOException e) {
            log.warn("NLP 연결 실패: {} {} ({})", method, target, e.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.NLP_UNAVAILABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.NLP_UNAVAILABLE);
        }
    }

    private static void write(HttpResponse<InputStream> nlp, InputStream body, HttpServletResponse response)
            throws IOException {
        response.setStatus(nlp.statusCode());
        for (String name : RESPONSE_HEADERS) {
            nlp.headers().firstValue(name).ifPresent(value -> response.setHeader(name, value));
        }
        nlp.headers().firstValueAsLong("Content-Length").ifPresent(response::setContentLengthLong);
        // X-Frame-Options 는 SecurityConfig 에서 (PDF 원본만 SAMEORIGIN)
        body.transferTo(response.getOutputStream());
        response.flushBuffer();
    }
}
