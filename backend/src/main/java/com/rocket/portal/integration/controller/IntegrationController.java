package com.rocket.portal.integration.controller;

import com.rocket.portal.integration.dto.CourseSummaryListResponse;
import com.rocket.portal.integration.dto.CourseSummaryResponse;
import com.rocket.portal.integration.service.IntegrationSummaryService;
import com.rocket.portal.security.ApiClientPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 연동 API (08-admin-system.md, 기능 F25). Authorization: Bearer &lt;서비스 토큰&gt; 으로만 부른다
 * ({@link com.rocket.portal.security.IntegrationSecurityConfig}).
 */
@RestController
@RequestMapping("/api/integration")
@RequiredArgsConstructor
public class IntegrationController {

    private final IntegrationSummaryService summaryService;

    @GetMapping("/courses/summary")
    public ResponseEntity<CourseSummaryListResponse> summaries(@AuthenticationPrincipal ApiClientPrincipal client,
                                                               @RequestParam(required = false) String business,
                                                               @RequestParam(required = false) LocalDate from) {
        return ResponseEntity.ok(summaryService.list(client, business, from));
    }

    @GetMapping("/courses/{externalKey}/summary")
    public ResponseEntity<CourseSummaryResponse> summary(@AuthenticationPrincipal ApiClientPrincipal client,
                                                         @PathVariable String externalKey) {
        return ResponseEntity.ok(summaryService.one(client, externalKey));
    }
}
