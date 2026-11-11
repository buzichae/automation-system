package com.rocket.portal.task.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.BulkReviewRequest;
import com.rocket.portal.task.dto.BulkReviewResponse;
import com.rocket.portal.task.dto.CompleteRequest;
import com.rocket.portal.task.dto.MemoRequest;
import com.rocket.portal.task.dto.TaskDetailResponse;
import com.rocket.portal.task.dto.TaskResponse;
import com.rocket.portal.task.service.TaskActionService;
import com.rocket.portal.task.service.TaskQueryService;
import com.rocket.portal.task.service.TaskSearchService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** 할 일 (02-tasks.md). 권한 판정은 서비스에서 */
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskQueryService taskQueryService;
    private final TaskActionService taskActionService;
    private final TaskSearchService taskSearchService;

    /** 내 할 일 (마감순, 상시는 맨 뒤) */
    @GetMapping("/my")
    public ResponseEntity<PageResponse<TaskResponse>> my(
            @AuthenticationPrincipal CurrentUser user,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String business,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Boolean done,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "dueDate,asc") String sort) {
        return ResponseEntity.ok(taskSearchService.my(user, date, scope,
                new TaskSearchService.Filter(business, status, courseId, stage, from, to, done, q, page, size, sort)));
    }

    /** 할 일 목록 (리더·관리자). 리더 확인 대기는 scope=leader&status=AWAITING_REVIEW */
    @GetMapping
    public ResponseEntity<PageResponse<TaskResponse>> list(
            @AuthenticationPrincipal CurrentUser user,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String business,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Boolean done,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "dueDate,asc") String sort) {
        return ResponseEntity.ok(taskSearchService.list(user, scope,
                new TaskSearchService.Filter(business, status, courseId, stage, from, to, done, q, page, size, sort)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TaskDetailResponse> detail(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
        return ResponseEntity.ok(taskQueryService.detail(user, id));
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<TaskDetailResponse> complete(@AuthenticationPrincipal CurrentUser user, @PathVariable long id,
                                                       @RequestBody(required = false) CompleteRequest body) {
        return ResponseEntity.ok(taskActionService.complete(user, id, body == null ? null : body.memo()));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<TaskDetailResponse> cancel(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
        return ResponseEntity.ok(taskActionService.cancel(user, id));
    }

    @PostMapping("/{id}/review")
    public ResponseEntity<TaskDetailResponse> review(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
        return ResponseEntity.ok(taskActionService.review(user, id));
    }

    @PostMapping("/{id}/review/cancel")
    public ResponseEntity<TaskDetailResponse> cancelReview(@AuthenticationPrincipal CurrentUser user,
                                                           @PathVariable long id) {
        return ResponseEntity.ok(taskActionService.cancelReview(user, id));
    }

    @PostMapping("/{id}/memo")
    public ResponseEntity<TaskDetailResponse> memo(@AuthenticationPrincipal CurrentUser user, @PathVariable long id,
                                                   @Valid @RequestBody MemoRequest body) {
        return ResponseEntity.ok(taskActionService.memo(user, id, body.memo()));
    }

    /** 일부가 실패해도 항상 200 */
    @PostMapping("/review")
    public ResponseEntity<BulkReviewResponse> reviewAll(@AuthenticationPrincipal CurrentUser user,
                                                        @Valid @RequestBody BulkReviewRequest body) {
        return ResponseEntity.ok(taskActionService.reviewAll(user, body.taskIds()));
    }
}
