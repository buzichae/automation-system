package com.rocket.portal.importer.controller;

import com.rocket.portal.importer.dto.ConfigPreviewResponse;
import com.rocket.portal.importer.service.ConfigExportService;
import com.rocket.portal.importer.service.ConfigImportService;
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

/** 설정 내보내기·가져오기 (08-admin-system.md, 기능 F26). 적용·기록은 {@link ImportController} */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class ConfigTransferController {

    private final ConfigExportService exportService;
    private final ConfigImportService importService;

    /** kind = templates · lists · settings */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal CurrentUser user,
                                         @RequestParam(required = false) String kind) {
        ConfigExportService.Export file = exportService.export(user, kind);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.body());
    }

    /** dryRun=true 만 받는다 (dryRun=false 는 서비스에서 400) */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ConfigPreviewResponse> preview(@AuthenticationPrincipal CurrentUser user,
                                                         @RequestParam(required = false) String kind,
                                                         @RequestParam(required = false) Boolean dryRun,
                                                         @RequestPart(value = "file", required = false) MultipartFile file) {
        return ResponseEntity.ok(importService.preview(user, kind, Boolean.TRUE.equals(dryRun), file));
    }
}
