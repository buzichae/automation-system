package com.rocket.portal.user.dto;

import jakarta.validation.constraints.Size;

/**
 * POST /api/admin/users/{id}/reject 요청. 본문은 없어도 된다.
 *
 * @param reason 거절 사유 (감사 로그에만 남김)
 */
public record RejectRequest(
        @Size(max = 500, message = "거절 사유는 500자까지 입력할 수 있습니다.") String reason
) {
}
