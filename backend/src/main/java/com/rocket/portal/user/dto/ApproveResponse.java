package com.rocket.portal.user.dto;

/**
 * POST /api/admin/users/{id}/approve 응답.
 *
 * @param linkedCourseCount 승인하면서 같은 이메일로 자동 연결된 과정 담당 자리 수 (질의응답 29번)
 */
public record ApproveResponse(UserResponse user, int linkedCourseCount) {
}
