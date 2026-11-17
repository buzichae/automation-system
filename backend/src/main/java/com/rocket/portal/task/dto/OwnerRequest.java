package com.rocket.portal.task.dto;

/**
 * 공통 업무를 맡을 사람 지정 (PUT /api/tasks/{id}/owner, 운영 측 답변 11/16). 백엔드 제안.
 *
 * @param email 그 과정 담당자의 이메일. null 이거나 비면 맡은 사람을 비움
 */
public record OwnerRequest(String email) {
}
