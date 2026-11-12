package com.rocket.portal.importer.dto;

import java.util.List;

/** 미리보기 결과. 적용할 때 jobId 를 쓴다 */
public record ImportPreviewResponse(long jobId, ImportCounts summary, List<ImportRowResponse> rows) {
}
