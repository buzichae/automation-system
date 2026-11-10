package com.rocket.portal.task.controller;

import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.BulkReviewRequest;
import com.rocket.portal.task.dto.BulkReviewResponse;
import com.rocket.portal.task.dto.CompleteRequest;
import com.rocket.portal.task.dto.MemoRequest;
import com.rocket.portal.task.dto.TaskDetailResponse;
import com.rocket.portal.task.service.TaskActionService;
import com.rocket.portal.task.service.TaskQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 할 일 (02-tasks.md). 권한 판정은 서비스에서 */
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final TaskQueryService taskQueryService;
    private final TaskActionService taskActionService;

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
