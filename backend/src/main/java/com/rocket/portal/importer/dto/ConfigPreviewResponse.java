package com.rocket.portal.importer.dto;

import java.util.List;

/**
 * 설정 가져오기 미리보기 (08-admin-system.md POST /api/admin/import). 저장하지 않고, 적용할 때 jobId 를 쓴다.
 * 명세서 구조 { jobId, changes: [{ target, add, change, missing }] } 에 same·error 건수와 줄 목록(rows)을 더했다.
 */
public record ConfigPreviewResponse(long jobId, String kind, List<TargetCounts> changes, List<Row> rows) {

    /** 묶음별 건수. target: templates · businesses · orgUnits · areas · settings */
    public record TargetCounts(String target, int add, int change, int same, int missing, int error) {
    }

    /**
     * 항목 하나.
     *
     * @param line    그 묶음 안 순번 (1부터). 「이번 파일에 없음」은 파일에 없어 null
     * @param key     템플릿 「사업 / 템플릿 키」, 사업·조직 단위 이름, 영역 code, 설정 settings
     * @param changes 「변경」일 때 바뀌는 값
     * @param errors  하나라도 있으면 적용할 수 없다 (예: UNKNOWN_BUSINESS → lists 를 먼저 가져오기)
     */
    public record Row(String target, Integer line, String key, ImportRowKind kind, List<FieldChange> changes,
                      List<ImportIssue> errors) {
    }
}
