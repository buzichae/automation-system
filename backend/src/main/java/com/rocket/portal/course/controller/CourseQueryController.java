package com.rocket.portal.course.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.course.dto.CourseChangeResponse;
import com.rocket.portal.course.dto.CourseResponse;
import com.rocket.portal.course.entity.CourseStatus;
import com.rocket.portal.course.service.CourseQueryService;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 과정 조회 (03-courses.md). 볼 수 있는 범위는 서비스에서 */
@RestController
@RequestMapping("/api/courses")
@RequiredArgsConstructor
public class CourseQueryController {

    private final CourseQueryService courseQueryService;

    @GetMapping
    public ResponseEntity<PageResponse<CourseResponse>> list(@AuthenticationPrincipal CurrentUser user,
                                                             @RequestParam(required = false) String business,
                                                             @RequestParam(required = false) CourseStatus status,
                                                             @RequestParam(required = false) String orgUnit,
                                                             @RequestParam(required = false) String q,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size,
                                                             @RequestParam(defaultValue = "startDate,desc") String sort) {
        return ResponseEntity.ok(courseQueryService.list(user, business, status, orgUnit, q, page, size, sort));
    }

    @GetMapping("/{id}")
    public ResponseEntity<CourseResponse> detail(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
        return ResponseEntity.ok(courseQueryService.detail(user, id));
    }

    @GetMapping("/{id}/tasks")
    public ResponseEntity<PageResponse<TaskResponse>> tasks(@AuthenticationPrincipal CurrentUser user,
                                                            @PathVariable long id,
                                                            @RequestParam(required = false) String stage,
                                                            @RequestParam(required = false) String status,
                                                            @RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "100") int size,
                                                            @RequestParam(defaultValue = "dueDate,asc") String sort) {
        return ResponseEntity.ok(courseQueryService.tasks(user, id, stage, status, page, size, sort));
    }

    @GetMapping("/{id}/changes")
    public ResponseEntity<PageResponse<CourseChangeResponse>> changes(@AuthenticationPrincipal CurrentUser user,
                                                                      @PathVariable long id,
                                                                      @RequestParam(defaultValue = "1") int page,
                                                                      @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(courseQueryService.changes(user, id, page, size));
    }
}
