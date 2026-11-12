package com.rocket.portal.importer.dto;

import java.util.List;

/**
 * 미리보기 줄 하나.
 *
 * @param line        데이터 줄 순번 (머리글 다음 줄이 1, 명세서 예시). 「이번 파일에 없음」은 파일에 줄이 없어 null
 * @param externalKey 비어 있으면 ""
 * @param name        파일의 과정명. 「이번 파일에 없음」은 등록된 과정명
 * @param changes     「변경」일 때 바뀌는 값. 그 밖에는 빈 목록
 * @param warnings    예: UNKNOWN_USER (없는 이메일은 미배정으로 등록, 29번)
 */
public record ImportRowResponse(
        Integer line,
        String externalKey,
        String name,
        ImportRowKind kind,
        List<FieldChange> changes,
        List<ImportIssue> errors,
        List<ImportIssue> warnings
) {
}
