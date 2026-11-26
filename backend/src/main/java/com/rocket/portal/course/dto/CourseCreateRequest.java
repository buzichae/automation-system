package com.rocket.portal.course.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 과정 등록 요청 (05-admin-courses.md POST /api/admin/courses).
 *
 * @param externalKey 외부 키, 시스템 전체에서 유일
 * @param business    사업 이름
 * @param orgUnit     조직 단위 이름
 * @param assignees   영역 이름 → 담당자 이메일들 (공동 담당 가능, 없는 이메일은 경고 후 미배정)
 */
public record CourseCreateRequest(
        @NotBlank(message = "외부 키를 입력해 주세요.") @Size(max = 50, message = "외부 키는 50자까지 입력할 수 있습니다.")
        String externalKey,
        @NotBlank(message = "사업을 입력해 주세요.") String business,
        @NotBlank(message = "과정명을 입력해 주세요.") @Size(max = 200, message = "과정명은 200자까지 입력할 수 있습니다.")
        String name,
        @NotNull(message = "시작일을 입력해 주세요.") LocalDate startDate,
        @NotNull(message = "종료일을 입력해 주세요.") LocalDate endDate,
        @NotNull(message = "정원을 입력해 주세요.") @PositiveOrZero(message = "정원은 0 이상이어야 합니다.")
        Integer capacity,
        @NotBlank(message = "조직 단위를 입력해 주세요.") String orgUnit,
        Map<String, List<String>> assignees
) {
}
