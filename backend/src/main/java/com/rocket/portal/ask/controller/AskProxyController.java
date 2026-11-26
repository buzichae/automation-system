package com.rocket.portal.ask.controller;

import com.rocket.portal.ask.service.NlpProxyService;
import com.rocket.portal.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 물어보기·문서 (명세서 v4 04-ask-documents.md, 07-admin-content.md). 모두 NLP 로 넘긴다 ({@link NlpProxyService}).
 * 경로·요청·응답은 NLP API 그대로(snake_case). 여기 적힌 경로만 넘기고 그 밖은 Spring 404.
 */
@RestController
@RequiredArgsConstructor
public class AskProxyController {

    /** 07: Spring 설정 API(/api/admin/settings)와 겹쳐서 이 경로만 이름이 다르다 */
    static final String ASK_SETTINGS = "/api/admin/ask-settings";
    private static final String NLP_SETTINGS = "/api/admin/settings";

    private final NlpProxyService proxy;

    // ------------------------------------------------------------------ 04 (로그인 사용자)

    @PostMapping({"/api/ask", "/api/ask/{logId}/select", "/api/ask/{logId}/no-answer"})
    public void ask(@AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
                    HttpServletResponse response) throws IOException {
        proxy.forward(request, response, user, NlpProxyService.pathOf(request), false);
    }

    @GetMapping({"/api/examples", "/api/documents", "/api/documents/{id}/pages/{page}", "/api/documents/{id}/file"})
    public void read(@AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
                     HttpServletResponse response) throws IOException {
        proxy.forward(request, response, user, NlpProxyService.pathOf(request), false);
    }

    // ------------------------------------------------------------------ 07 (관리자)

    @GetMapping({"/api/admin/knowledge", "/api/admin/questions", "/api/admin/jobs/{jobId}"})
    public void adminRead(@AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
                          HttpServletResponse response) throws IOException {
        proxy.forward(request, response, user, NlpProxyService.pathOf(request), true);
    }

    @PostMapping({NlpProxyService.RAW_UPLOAD_PATH, "/api/admin/intents", "/api/admin/examples", "/api/admin/qa",
            "/api/admin/questions/{id}/resolve"})
    public void adminWrite(@AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
                           HttpServletResponse response) throws IOException {
        proxy.forward(request, response, user, NlpProxyService.pathOf(request), true);
    }

    @PatchMapping(ASK_SETTINGS)
    public void askSettings(@AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
                            HttpServletResponse response) throws IOException {
        proxy.forward(request, response, user, NLP_SETTINGS, true);
    }
}
