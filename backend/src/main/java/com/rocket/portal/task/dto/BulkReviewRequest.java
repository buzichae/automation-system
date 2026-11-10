package com.rocket.portal.task.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 리더 확인 일괄 요청 (02-tasks.md POST /api/tasks/review) */
public record BulkReviewRequest(
        @NotEmpty(message = "확인할 할 일을 골라 주세요.")
        List<@NotNull(message = "할 일 ID 가 비어 있습니다.") Long> taskIds
) {
}
