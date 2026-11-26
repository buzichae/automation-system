package com.rocket.portal.admin.controller;

import com.rocket.portal.admin.dto.SettingResponse;
import com.rocket.portal.admin.service.SettingService;
import com.rocket.portal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/** 관리자 설정 (08-admin-system.md, 기능 F14·F20). 관리자 전용 — 판정은 서비스에서 */
@RestController
@RequestMapping("/api/admin/settings")
@RequiredArgsConstructor
public class AdminSettingController {

    private final SettingService settingService;

    @GetMapping
    public ResponseEntity<SettingResponse> get(@AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(settingService.get(user));
    }

    /** 바뀐 필드만 보낸다. 읽기 전용 필드는 400 */
    @PatchMapping
    public ResponseEntity<SettingResponse> update(@AuthenticationPrincipal CurrentUser user,
                                                  @RequestBody JsonNode body) {
        return ResponseEntity.ok(settingService.update(user, body));
    }

    /** 설정된 채널로 테스트 알림. 실패하면 502 ALERT_SEND_FAILED */
    @PostMapping("/alert-test")
    public ResponseEntity<Map<String, Boolean>> alertTest(@AuthenticationPrincipal CurrentUser user) {
        settingService.sendTestAlert(user);
        return ResponseEntity.ok(Map.of("sent", true));
    }
}
