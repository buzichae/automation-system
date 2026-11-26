package com.rocket.portal.user.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * POST /api/admin/users 요청. 관리자가 사람을 미리 등록한다 (운영 측 답변 11/16: 관리자가 이메일·이름 등을 넣어
 * 한 명씩 권한을 주는 구조). 명세서에 없는 API 라 형식은 백엔드 제안이고, 승인({@link ApproveRequest})에 이메일만 더했다.
 *
 * @param email   로그인할 이메일. 앞뒤 공백 제거·소문자로 저장
 * @param name    이름. 앞뒤 공백 제거, 50자 이하
 * @param roles   줄 역할. 최소 1줄
 * @param areas   소속 영역 이름. 한 사람당 하나까지
 * @param orgUnit 소속 조직 단위 이름
 */
public record UserCreateRequest(
        @NotBlank(message = "이메일을 입력해 주세요.") @Email(message = "이메일 형식이 아닙니다.")
        @Size(max = 255, message = "이메일은 255자 이하로 입력해 주세요.") String email,
        @NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50, message = "이름은 50자 이하로 입력해 주세요.") String name,
        @NotEmpty(message = "역할을 하나 이상 지정해 주세요.") List<@NotNull(message = "역할 줄이 비어 있습니다.") @Valid RoleRequest> roles,
        @Size(max = 1, message = "소속 영역은 하나만 지정할 수 있습니다.") List<String> areas,
        @NotBlank(message = "소속 조직 단위를 입력해 주세요.") String orgUnit
) {

    /** 앞뒤 공백은 검증 전에 뗀다 (복사해 붙인 이메일) */
    public UserCreateRequest {
        email = email == null ? null : email.strip();
    }

    public List<String> areasOrEmpty() {
        return areas == null ? List.of() : areas;
    }
}
