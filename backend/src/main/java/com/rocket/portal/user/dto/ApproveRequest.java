package com.rocket.portal.user.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * POST /api/admin/users/{id}/approve 요청.
 *
 * @param name    사용자 이름. 승인하면서 입력한다 (운영 측 답변 11/16: Google 로그인은 이메일만 저장하므로
 *                승인할 때 이름을 넣음). 앞뒤 공백 제거, 50자 이하
 * @param roles   줄 역할. 승인은 「신규 사용자에게 권한 하나를 부여」(질의응답 9번)라 최소 1줄
 * @param areas   소속 영역 이름. 한 사람당 하나까지 (운영 측 답변)
 * @param orgUnit 소속 조직 단위 이름
 */
public record ApproveRequest(
        @NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50, message = "이름은 50자 이하로 입력해 주세요.") String name,
        @NotEmpty(message = "역할을 하나 이상 지정해 주세요.") List<@NotNull(message = "역할 줄이 비어 있습니다.") @Valid RoleRequest> roles,
        @Size(max = 1, message = "소속 영역은 하나만 지정할 수 있습니다.") List<String> areas,
        @NotBlank(message = "소속 조직 단위를 입력해 주세요.") String orgUnit
) {

    public List<String> areasOrEmpty() {
        return areas == null ? List.of() : areas;
    }
}
