package com.rocket.portal.user.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.user.dto.ApproveRequest;
import com.rocket.portal.user.dto.ApproveResponse;
import com.rocket.portal.user.dto.RejectRequest;
import com.rocket.portal.user.dto.RolesRequest;
import com.rocket.portal.user.dto.UserCreateRequest;
import com.rocket.portal.user.dto.UserEnvelope;
import com.rocket.portal.user.dto.UserResponse;
import com.rocket.portal.user.dto.UserUpdateRequest;
import com.rocket.portal.user.entity.UserStatus;
import com.rocket.portal.user.service.AdminUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가입 승인·역할 부여·사용자 수정 (06-admin-users-master.md, F01 F02 F27).
 * 권한 판정은 서비스(→ security/RolePolicy)에서 한다.
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService adminUserService;

    /** 사용자 목록. 관리자는 전체, 리더는 승인 대기만 */
    @GetMapping
    public ResponseEntity<PageResponse<UserResponse>> list(@AuthenticationPrincipal CurrentUser user,
                                                           @RequestParam(required = false) UserStatus status,
                                                           @RequestParam(required = false) String q,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminUserService.list(user, status, q, page, size));
    }

    /** 사용자 미리 등록 (관리자 전용, 바로 활성). 운영 측 답변 11/16, 백엔드 제안 */
    @PostMapping
    public ResponseEntity<ApproveResponse> create(@AuthenticationPrincipal CurrentUser user,
                                                  @Valid @RequestBody UserCreateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminUserService.create(user, body));
    }

    /** 가입 거절 (승인 대기 → 비활성). 본문(사유)은 없어도 된다 */
    @PostMapping("/{id}/reject")
    public ResponseEntity<UserEnvelope> reject(@AuthenticationPrincipal CurrentUser user,
                                               @PathVariable Long id,
                                               @Valid @RequestBody(required = false) RejectRequest body) {
        return ResponseEntity.ok(new UserEnvelope(
                adminUserService.reject(user, id, body == null ? null : body.reason())));
    }

    /** 가입 승인과 역할 지정. 관리자, 또는 조직 단위 리더(자기 조직 단위 소속으로만) */
    @PostMapping("/{id}/approve")
    public ResponseEntity<ApproveResponse> approve(@AuthenticationPrincipal CurrentUser user,
                                                   @PathVariable Long id,
                                                   @Valid @RequestBody ApproveRequest body) {
        return ResponseEntity.ok(adminUserService.approve(user, id, body));
    }

    /** 사용자 수정 (이름·소속·영역·활성/비활성). 관리자 전용. 바뀐 필드만 보낸다 */
    @PatchMapping("/{id}")
    public ResponseEntity<UserEnvelope> update(@AuthenticationPrincipal CurrentUser user,
                                               @PathVariable Long id,
                                               @Valid @RequestBody UserUpdateRequest body) {
        return ResponseEntity.ok(new UserEnvelope(adminUserService.update(user, id, body)));
    }

    /** 역할·범위 변경 (통째로 교체) */
    @PutMapping("/{id}/roles")
    public ResponseEntity<UserEnvelope> replaceRoles(@AuthenticationPrincipal CurrentUser user,
                                                     @PathVariable Long id,
                                                     @Valid @RequestBody RolesRequest body) {
        return ResponseEntity.ok(new UserEnvelope(adminUserService.replaceRoles(user, id, body.roles())));
    }
}
