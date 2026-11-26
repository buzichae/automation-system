package com.rocket.portal.importer.controller;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.importer.dto.ImportApplyResponse;
import com.rocket.portal.importer.dto.ImportJobResponse;
import com.rocket.portal.importer.service.CourseImportService;
import com.rocket.portal.importer.service.ImportApplyService;
import com.rocket.portal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 가져오기 적용·기록 (05-admin-courses.md 과정, 08-admin-system.md 설정) */
@RestController
@RequestMapping("/api/admin/imports")
@RequiredArgsConstructor
public class ImportController {

    private final CourseImportService courseImportService;
    private final ImportApplyService importApplyService;

    @PostMapping("/{jobId}/apply")
    public ResponseEntity<ImportApplyResponse> apply(@AuthenticationPrincipal CurrentUser user,
                                                     @PathVariable long jobId) {
        return ResponseEntity.ok(importApplyService.apply(user, jobId));
    }

    @GetMapping
    public ResponseEntity<PageResponse<ImportJobResponse>> history(@AuthenticationPrincipal CurrentUser user,
                                                                   @RequestParam(defaultValue = "1") int page,
                                                                   @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(courseImportService.history(user, page, size));
    }
}
