package com.rocket.portal.master.controller;

import com.rocket.portal.master.dto.AreaRequest;
import com.rocket.portal.master.dto.AreaResponse;
import com.rocket.portal.master.dto.BusinessRequest;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.dto.OrgUnitRequest;
import com.rocket.portal.master.dto.OrgUnitResponse;
import com.rocket.portal.master.service.MasterAdminService;
import com.rocket.portal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 기준 정보 등록·수정 (06-admin-users-master.md, F26). 관리자 전용. 목록은 {@link MasterController}.
 * 삭제 API 는 없고 active=false 로 끈다.
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminMasterController {

    private final MasterAdminService masterAdminService;

    @PostMapping("/businesses")
    public ResponseEntity<BusinessResponse> createBusiness(@AuthenticationPrincipal CurrentUser user,
                                                           @RequestBody BusinessRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(masterAdminService.createBusiness(user, body));
    }

    @PatchMapping("/businesses/{id}")
    public ResponseEntity<BusinessResponse> updateBusiness(@AuthenticationPrincipal CurrentUser user,
                                                           @PathVariable Long id,
                                                           @RequestBody BusinessRequest body) {
        return ResponseEntity.ok(masterAdminService.updateBusiness(user, id, body));
    }

    @PostMapping("/areas")
    public ResponseEntity<AreaResponse> createArea(@AuthenticationPrincipal CurrentUser user,
                                                   @RequestBody AreaRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(masterAdminService.createArea(user, body));
    }

    @PatchMapping("/areas/{id}")
    public ResponseEntity<AreaResponse> updateArea(@AuthenticationPrincipal CurrentUser user,
                                                   @PathVariable Long id,
                                                   @RequestBody AreaRequest body) {
        return ResponseEntity.ok(masterAdminService.updateArea(user, id, body));
    }

    @PostMapping("/org-units")
    public ResponseEntity<OrgUnitResponse> createOrgUnit(@AuthenticationPrincipal CurrentUser user,
                                                         @RequestBody OrgUnitRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(masterAdminService.createOrgUnit(user, body));
    }

    @PatchMapping("/org-units/{id}")
    public ResponseEntity<OrgUnitResponse> updateOrgUnit(@AuthenticationPrincipal CurrentUser user,
                                                         @PathVariable Long id,
                                                         @RequestBody OrgUnitRequest body) {
        return ResponseEntity.ok(masterAdminService.updateOrgUnit(user, id, body));
    }
}
