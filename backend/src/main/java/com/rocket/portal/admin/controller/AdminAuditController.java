package com.rocket.portal.admin.controller;

import com.rocket.portal.admin.dto.AuditLogResponse;
import com.rocket.portal.admin.service.AuditQueryService;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** 감사 로그 조회 (08-admin-system.md, 기능 F19). 관리자 전용 */
@RestController
@RequestMapping("/api/admin/audit")
@RequiredArgsConstructor
public class AdminAuditController {

    private final AuditQueryService auditQueryService;

    @GetMapping
    public ResponseEntity<PageResponse<AuditLogResponse>> list(@AuthenticationPrincipal CurrentUser user,
                                                               @RequestParam(required = false) LocalDate from,
                                                               @RequestParam(required = false) LocalDate to,
                                                               @RequestParam(name = "user", required = false) String userEmail,
                                                               @RequestParam(required = false) String action,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(auditQueryService.list(user, from, to, userEmail, action, page, size));
    }
}
