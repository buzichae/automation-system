package com.rocket.portal.user.dto;

import com.rocket.portal.user.entity.UserStatus;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * PATCH /api/admin/users/{id} 요청 (06-admin-users-master.md). 바뀐 필드만 보낸다(null = 그대로).
 *
 * @param orgUnit 소속 조직 단위 이름
 * @param areas   소속 영역 이름. 한 사람당 하나까지 (운영 측 답변). 빈 배열이면 영역 없음
 * @param status  ACTIVE / INACTIVE 만. 승인 대기는 승인·거절 API 로 처리한다
 */
public record UserUpdateRequest(
        String name,
        String orgUnit,
        @Size(max = 1, message = "소속 영역은 하나만 지정할 수 있습니다.") List<String> areas,
        UserStatus status
) {
}
