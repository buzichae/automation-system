package com.rocket.portal.importer.controller;

import com.rocket.portal.importer.dto.ImportPreviewResponse;
import com.rocket.portal.importer.service.CourseImportService;
import com.rocket.portal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/** 과정 CSV 양식·미리보기 (05-admin-courses.md). 적용·기록은 {@link ImportController} */
@RestController
@RequestMapping("/api/admin/courses/import")
@RequiredArgsConstructor
public class CourseImportController {

    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final CourseImportService courseImportService;

    @GetMapping("/template.csv")
    public ResponseEntity<byte[]> template(@AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("course_import_template.csv").build().toString())
                .body(courseImportService.template(user));
    }

    /** dryRun=true 만 받는다 (dryRun=false 는 서비스에서 400) */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportPreviewResponse> preview(@AuthenticationPrincipal CurrentUser user,
                                                         @RequestParam(required = false) Boolean dryRun,
                                                         @RequestPart(value = "file", required = false) MultipartFile file) {
        return ResponseEntity.ok(courseImportService.preview(user, Boolean.TRUE.equals(dryRun), file));
    }
}
