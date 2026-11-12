package com.rocket.portal.master.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** 회사 휴무일 추가 요청 (06-admin-users-master.md POST /api/admin/holidays) */
public record HolidayRequest(
        @NotNull(message = "날짜를 입력해 주세요.") LocalDate date,
        @NotBlank(message = "이름을 입력해 주세요.") @Size(max = 100, message = "이름은 100자 이하여야 합니다.") String name
) {
}
