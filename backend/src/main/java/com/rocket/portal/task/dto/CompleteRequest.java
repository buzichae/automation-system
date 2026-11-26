package com.rocket.portal.task.dto;

/** 완료 요청 (02-tasks.md POST /api/tasks/{id}/complete). 본문 없이 보내도 된다 */
public record CompleteRequest(String memo) {
}
