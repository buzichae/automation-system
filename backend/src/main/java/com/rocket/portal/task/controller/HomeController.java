package com.rocket.portal.task.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.AssigneeHomeResponse;
import com.rocket.portal.task.dto.FeedItem;
import com.rocket.portal.task.dto.LeaderHomeResponse;
import com.rocket.portal.task.service.HomeService;
import com.rocket.portal.task.service.LeaderHomeService;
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
    private final LeaderHomeService leaderHomeService;

    /** 담당자 홈 숫자와 이번 주 마감. business 가 없으면 전체 사업 */
    @GetMapping("/assignee")
    public ResponseEntity<AssigneeHomeResponse> assignee(@AuthenticationPrincipal CurrentUser user,
                                                         @RequestParam(required = false) String business) {
        return ResponseEntity.ok(homeService.assignee(user, business));
    }

    /** 리더 홈 (리더·관리자). business 가 없으면 전체 사업 */
    @GetMapping("/leader")
    public ResponseEntity<LeaderHomeResponse> leader(@AuthenticationPrincipal CurrentUser user,
                                                     @RequestParam(required = false) String business) {
        return ResponseEntity.ok(leaderHomeService.leader(user, business));
    }

    /** 리더 범위 처리 기록, 최신순 (리더·관리자). business 는 리더 홈과 맞추려고 더한 선택 파라미터 */
    @GetMapping("/leader/feed")
    public ResponseEntity<PageResponse<FeedItem>> leaderFeed(@AuthenticationPrincipal CurrentUser user,
                                                             @RequestParam(required = false) String business,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "12") int size) {
        return ResponseEntity.ok(leaderHomeService.feed(user, business, page, size));
    }
}
