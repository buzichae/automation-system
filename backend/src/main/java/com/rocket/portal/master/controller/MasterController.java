package com.rocket.portal.master.controller;

import com.rocket.portal.common.response.ListResponse;
import com.rocket.portal.master.dto.AreaResponse;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.dto.HolidayResponse;
import com.rocket.portal.master.dto.OrgUnitResponse;
import com.rocket.portal.master.service.MasterQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 기준 정보 목록 (01-auth.md). 가입 승인 화면의 조직 단위·영역 고르기, 과정 화면의 담당자 칸 순서, 템플릿·과정 화면의 사업 고르기에 쓴다 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MasterController {

    private final MasterQueryService masterQueryService;

    @GetMapping("/areas")
    public ResponseEntity<ListResponse<AreaResponse>> areas() {
        return ResponseEntity.ok(new ListResponse<>(masterQueryService.areas()));
    }

    @GetMapping("/businesses")
    public ResponseEntity<ListResponse<BusinessResponse>> businesses() {
        return ResponseEntity.ok(new ListResponse<>(masterQueryService.businesses()));
    }

    /** 공휴일·휴무일 (명세서 제안). 마감 계산에 쓰는 쉬는 날 */
    @GetMapping("/holidays")
    public ResponseEntity<ListResponse<HolidayResponse>> holidays(@RequestParam(required = false) Integer year) {
        return ResponseEntity.ok(new ListResponse<>(masterQueryService.holidays(year)));
    }

    @GetMapping("/org-units")
    public ResponseEntity<ListResponse<OrgUnitResponse>> orgUnits() {
        return ResponseEntity.ok(new ListResponse<>(masterQueryService.orgUnits()));
    }
}
