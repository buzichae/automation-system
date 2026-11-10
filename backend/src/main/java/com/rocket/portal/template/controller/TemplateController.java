package com.rocket.portal.template.controller;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.ListResponse;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.template.dto.PreviewRequest;
import com.rocket.portal.template.dto.PreviewResponse;
import com.rocket.portal.template.dto.TemplateRequest;
import com.rocket.portal.template.dto.TemplateResponse;
import com.rocket.portal.template.dto.TemplateUpdateResponse;
import com.rocket.portal.template.service.TemplateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.Set;

/** 할 일 템플릿 관리 (05-admin-courses.md). 관리자 전용 — 판정은 서비스에서 */
@RestController
@RequestMapping("/api/admin/templates")
@RequiredArgsConstructor
public class TemplateController {

    private final TemplateService templateService;
    private final JsonMapper jsonMapper;

    @GetMapping
    public ResponseEntity<ListResponse<TemplateResponse>> list(@AuthenticationPrincipal CurrentUser user,
                                                               @RequestParam(required = false) String business) {
        return ResponseEntity.ok(new ListResponse<>(templateService.list(user, business)));
    }

    @PostMapping
    public ResponseEntity<TemplateResponse> create(@AuthenticationPrincipal CurrentUser user,
                                                   @RequestBody TemplateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(templateService.create(user, body));
    }

    /** 바뀐 필드만. 「안 보낸 필드」와 「null 로 지우기」를 구분하려고 본문을 JSON 트리로 받는다 */
    @PatchMapping("/{id}")
    public ResponseEntity<TemplateUpdateResponse> update(@AuthenticationPrincipal CurrentUser user,
                                                         @PathVariable Long id,
                                                         @RequestBody JsonNode body) {
        if (!body.isObject()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "요청 본문은 JSON 객체여야 합니다.");
        }
        Set<String> present = new HashSet<>();
        body.properties().forEach(e -> present.add(e.getKey()));
        TemplateRequest request = jsonMapper.treeToValue(body, TemplateRequest.class);
        return ResponseEntity.ok(templateService.update(user, id, request, present));
    }

    @PostMapping("/preview")
    public ResponseEntity<PreviewResponse> preview(@AuthenticationPrincipal CurrentUser user,
                                                   @Valid @RequestBody PreviewRequest body) {
        return ResponseEntity.ok(templateService.preview(user, body));
    }
}
