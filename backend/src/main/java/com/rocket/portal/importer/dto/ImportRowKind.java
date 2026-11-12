package com.rocket.portal.importer.dto;

/**
 * 가져오기 줄 분류 (05-admin-courses.md, import_job_row.result).
 * 추가 · 변경 · 그대로 · 이번 파일에 없음(지우지 않음, 28번) · 오류(하나라도 있으면 적용 불가, 27번)
 */
public enum ImportRowKind {
    ADD, CHANGE, SAME, MISSING, ERROR
}
