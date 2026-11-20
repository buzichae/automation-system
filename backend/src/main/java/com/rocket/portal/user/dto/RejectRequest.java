package com.rocket.portal.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * POST /api/admin/users/{id}/reject 요청. 거절 사유는 필수 (리더 승인 화면이 필수로 받음, 관리자 팝업도 맞춤)
 *
 * @param reason 거절 사유 (감사 로그에만 남김)
 */
public record RejectRequest(
        @NotBlank(message = "거절 사유를 입력해 주세요.")
        @Size(max = 500, message = "거절 사유는 500자까지 입력할 수 있습니다.") String reason
) {
}
