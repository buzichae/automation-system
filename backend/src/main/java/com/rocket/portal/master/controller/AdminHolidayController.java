package com.rocket.portal.master.controller;

import com.rocket.portal.master.dto.HolidayAdminResponses.Created;
import com.rocket.portal.master.dto.HolidayAdminResponses.Deleted;
import com.rocket.portal.master.dto.HolidayAdminResponses.Impact;
import com.rocket.portal.master.dto.HolidayAdminResponses.SyncStatus;
import com.rocket.portal.master.dto.HolidayAdminResponses.Synced;
import com.rocket.portal.master.dto.HolidayRequest;
import com.rocket.portal.master.service.HolidayAdminService;
import com.rocket.portal.security.CurrentUser;
import jakarta.validation.Valid;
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

/**
 * 휴무일 관리 (06-admin-users-master.md, F13, 질의응답 25번). 관리자 전용. 목록은 GET /api/holidays.
 */
@RestController
@RequestMapping("/api/admin/holidays")
@RequiredArgsConstructor
public class AdminHolidayController {

    private final HolidayAdminService holidayAdminService;

    /** 이 날짜가 쉬는 날이 되면(이미 쉬는 날이면 풀리면) 마감이 바뀌는 미완료 할 일 수 */
    @GetMapping("/impact")
    public ResponseEntity<Impact> impact(@AuthenticationPrincipal CurrentUser user, @RequestParam LocalDate date) {
        return ResponseEntity.ok(holidayAdminService.impact(user, date));
    }

    /** 회사 휴무일 추가. 미완료 할 일 마감을 다시 계산한다 */
    @PostMapping
    public ResponseEntity<Created> create(@AuthenticationPrincipal CurrentUser user,
                                          @Valid @RequestBody HolidayRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(holidayAdminService.create(user, body));
    }

    /** 회사 휴무일 삭제. 공휴일(API)은 403 HOLIDAY_READONLY */
    @DeleteMapping("/{id}")
    public ResponseEntity<Deleted> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        return ResponseEntity.ok(holidayAdminService.delete(user, id));
    }

    /** 공휴일 갱신 (공공데이터포털 특일 정보 API). 실패하면 502 HOLIDAY_SYNC_FAILED (기존 목록 유지) */
    @PostMapping("/sync")
    public ResponseEntity<Synced> sync(@AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(holidayAdminService.sync(user));
    }

    /** 마지막 공휴일 갱신 결과와 API 키 설정 여부 */
    @GetMapping("/sync-status")
    public ResponseEntity<SyncStatus> syncStatus(@AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(holidayAdminService.syncStatus(user));
    }
}
