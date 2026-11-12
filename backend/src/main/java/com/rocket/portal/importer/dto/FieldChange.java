package com.rocket.portal.importer.dto;

/**
 * 「변경」 줄에서 바뀌는 값 하나.
 *
 * @param field  name · startDate · endDate · capacity · orgUnit · assignee_&lt;영역 code&gt;
 * @param before 지금 값 (없으면 null). 담당자는 이메일을 ; 로 이은 값
 * @param after  파일의 값 (없으면 null)
 */
public record FieldChange(String field, String before, String after) {
}
