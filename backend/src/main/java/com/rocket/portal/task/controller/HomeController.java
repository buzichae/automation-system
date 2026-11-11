package com.rocket.portal.task.controller;

import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.AssigneeHomeResponse;
import com.rocket.portal.task.service.HomeService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 홈 집계 (02-tasks.md) */
@RestController
@RequestMapping("/api/home")
@RequiredArgsConstructor
public class HomeController {

    private final HomeService homeService;

    /** 담당자 홈 숫자와 이번 주 마감. business 가 없으면 전체 사업 */
    @GetMapping("/assignee")
    public ResponseEntity<AssigneeHomeResponse> assignee(@AuthenticationPrincipal CurrentUser user,
                                                         @RequestParam(required = false) String business) {
        return ResponseEntity.ok(homeService.assignee(user, business));
    }
}
