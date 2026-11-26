package com.rocket.portal.user.dto;

/**
 * POST /api/admin/users/{id}/approve 응답. 사용자 미리 등록(POST /api/admin/users)도 같은 모양.
 *
 * @param linkedCourseCount 승인·등록하면서 같은 이메일로 자동 연결된 과정 담당 자리 수 (질의응답 29번)
 */
public record ApproveResponse(UserResponse user, int linkedCourseCount) {
}
