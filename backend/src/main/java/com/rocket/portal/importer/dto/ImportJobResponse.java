package com.rocket.portal.importer.dto;

import com.rocket.portal.task.dto.TaskPerson;

import java.time.OffsetDateTime;

/**
 * 가져오기 기록 한 건 (GET /api/admin/imports).
 *
 * @param kind   COURSE (과정 CSV) · TEMPLATE · LIST · SETTING (설정 가져오기)
 * @param at     적용했으면 적용 시각, 아니면 미리보기 시각
 * @param status PREVIEW · APPLIED · CANCELED
 */
public record ImportJobResponse(
        long id,
        String kind,
        String fileName,
        TaskPerson actor,
        OffsetDateTime at,
        String status,
        ImportCounts counts
) {
}
