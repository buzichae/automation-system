package com.rocket.portal.task.dto;

import com.rocket.portal.common.exception.ErrorCode;

import java.util.List;

/**
 * 리더 확인 일괄 결과 (02-tasks.md POST /api/tasks/review). 일부가 실패해도 성공한 건은 반영되고 항상 200.
 *
 * @param succeeded 확인된 할 일 ID (요청 순서)
 * @param failed    실패한 할 일과 오류 코드 (단건 확인 API 와 같은 코드)
 */
public record BulkReviewResponse(List<Long> succeeded, List<Failure> failed) {

    public record Failure(Long id, ErrorCode code) {
    }
}
