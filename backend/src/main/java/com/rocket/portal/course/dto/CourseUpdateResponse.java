package com.rocket.portal.course.dto;

/**
 * 과정 변경 결과. 일정을 바꾸지 않았으면 건수는 모두 0.
 *
 * @param recalculatedCount   다시 계산된 미완료 할 일 (바뀜·새로 생김·필요 없어짐)
 * @param keptDoneCount       그대로 둔 완료 할 일
 * @param needsAttentionCount 주기가 어긋나 새로 확인 필요가 된 완료 할 일 (26번)
 */
public record CourseUpdateResponse(CourseResponse course, int recalculatedCount, int keptDoneCount,
                                   int needsAttentionCount) {
}
