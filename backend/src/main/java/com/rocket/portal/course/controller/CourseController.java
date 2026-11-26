package com.rocket.portal.course.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.course.dto.CourseCreateRequest;
import com.rocket.portal.course.dto.CourseCreateResponse;
import com.rocket.portal.course.dto.CourseDeleteResponse;
import com.rocket.portal.course.dto.CourseResponse;
import com.rocket.portal.course.dto.CourseUpdateRequest;
import com.rocket.portal.course.dto.CourseUpdateResponse;
import com.rocket.portal.course.dto.ReschedulePreviewRequest;
import com.rocket.portal.course.dto.ReschedulePreviewResponse;
import com.rocket.portal.course.entity.CourseStatus;
import com.rocket.portal.course.service.CourseService;
import com.rocket.portal.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 과정 관리 (05-admin-courses.md). 권한 판정은 서비스에서 (배정 변경만 리더도 가능) */
@RestController
@RequestMapping("/api/admin/courses")
@RequiredArgsConstructor
public class CourseController {

    private final CourseService courseService;

    @GetMapping
    public ResponseEntity<PageResponse<CourseResponse>> list(@AuthenticationPrincipal CurrentUser user,
                                                             @RequestParam(required = false) String business,
                                                             @RequestParam(required = false) CourseStatus status,
                                                             @RequestParam(defaultValue = "false") boolean warning,
                                                             @RequestParam(required = false) String q,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size,
                                                             @RequestParam(defaultValue = "startDate,desc") String sort,
                                                             @RequestParam(defaultValue = "false") boolean archived) {
        return ResponseEntity.ok(courseService.list(user, business, status, warning, q, page, size, sort, archived));
    }

    @PostMapping
    public ResponseEntity<CourseCreateResponse> create(@AuthenticationPrincipal CurrentUser user,
                                                       @Valid @RequestBody CourseCreateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(courseService.create(user, body));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<CourseUpdateResponse> update(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable Long id,
                                                       @RequestBody CourseUpdateRequest body) {
        return ResponseEntity.ok(courseService.update(user, id, body));
    }

    @PostMapping("/{id}/reschedule-preview")
    public ResponseEntity<ReschedulePreviewResponse> previewReschedule(@AuthenticationPrincipal CurrentUser user,
                                                                       @PathVariable Long id,
                                                                       @Valid @RequestBody ReschedulePreviewRequest body) {
        return ResponseEntity.ok(courseService.previewReschedule(user, id, body));
    }

    /** 과정 삭제. 처리 기록이 있으면 보관(ARCHIVED), 없으면 실제 삭제(DELETED) (질의응답 28번) */
    @DeleteMapping("/{id}")
    public ResponseEntity<CourseDeleteResponse> delete(@AuthenticationPrincipal CurrentUser user,
                                                       @PathVariable Long id) {
        return ResponseEntity.ok(courseService.delete(user, id));
    }

    /** 보관한 과정 복원. 응답은 과정 관리 목록의 항목과 같은 구조 */
    @PostMapping("/{id}/restore")
    public ResponseEntity<CourseResponse> restore(@AuthenticationPrincipal CurrentUser user,
                                                  @PathVariable Long id) {
        return ResponseEntity.ok(courseService.restore(user, id));
    }
}
