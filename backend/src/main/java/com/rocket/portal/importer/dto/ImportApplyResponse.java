package com.rocket.portal.importer.dto;

/**
 * 적용 결과.
 *
 * @param recalculatedTasks 일정이 바뀐 과정에서 다시 계산한 미완료 할 일 수 (완료 할 일은 그대로, C01)
 */
public record ImportApplyResponse(int added, int changed, int recalculatedTasks) {
}
