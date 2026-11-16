package com.rocket.portal.integration.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.integration.dto.ApiCallLogResponse;
import com.rocket.portal.integration.dto.ApiClientRequest;
import com.rocket.portal.integration.dto.ApiClientResponse;
import com.rocket.portal.integration.dto.IssuedApiClientResponse;
import com.rocket.portal.integration.service.ApiClientService;
import com.rocket.portal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** 서비스 토큰 관리 (08-admin-system.md, 기능 F25). 관리자 전용 */
@RestController
@RequestMapping("/api/admin/api-clients")
@RequiredArgsConstructor
public class ApiClientController {

    private final ApiClientService apiClientService;

    @PostMapping
    public ResponseEntity<IssuedApiClientResponse> issue(@AuthenticationPrincipal CurrentUser user,
                                                         @RequestBody(required = false) ApiClientRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(apiClientService.issue(user, request));
    }

    @GetMapping
    public ResponseEntity<PageResponse<ApiClientResponse>> list(@AuthenticationPrincipal CurrentUser user,
                                                                @RequestParam(defaultValue = "1") int page,
                                                                @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(apiClientService.list(user, page, size));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
        apiClientService.revoke(user, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/logs")
    public ResponseEntity<PageResponse<ApiCallLogResponse>> logs(@AuthenticationPrincipal CurrentUser user,
                                                                 @RequestParam(required = false) Long clientId,
                                                                 @RequestParam(required = false) LocalDate from,
                                                                 @RequestParam(required = false) LocalDate to,
                                                                 @RequestParam(defaultValue = "1") int page,
                                                                 @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(apiClientService.logs(user, clientId, from, to, page, size));
    }
}
