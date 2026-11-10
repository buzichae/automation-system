package com.rocket.portal.task.dto;

import jakarta.validation.constraints.NotBlank;

/** 상시 업무 메모 (02-tasks.md POST /api/tasks/{id}/memo) */
public record MemoRequest(
        @NotBlank(message = "메모를 입력해 주세요.")
        String memo
) {
}
