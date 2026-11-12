package com.rocket.portal.task.dto;

import com.rocket.portal.user.entity.ScopeType;

import java.time.LocalDate;
import java.util.List;

/**
 * 리더 홈 (02-tasks.md GET /api/home/leader, 구조는 명세서 제안).
 *
 * @param scopes         내 리더 범위 (여러 줄이면 모두). 관리자는 ALL
 * @param publicOrgUnits 폐쇄된(전체 공개) 조직 단위 이름 (10·17번)
 * @param awaitingReview 리더 범위의 확인 대기 수 (GET /api/tasks?scope=leader&amp;status=AWAITING_REVIEW 의 total 과 같음)
 * @param overdueTrend   최근 6주(월~일), 오래된 주부터
 * @param courseProgress 끝나지 않은 과정별 진행률 (과정 목록·상세의 progress 와 같은 값)
 * @param feed           최근 처리 기록 첫 쪽 (GET /api/home/leader/feed 첫 쪽과 같음)
 */
public record LeaderHomeResponse(
        List<Scope> scopes,
        List<String> publicOrgUnits,
        long awaitingReview,
        List<TrendWeek> overdueTrend,
        List<CourseProgress> courseProgress,
        List<FeedItem> feed
) {

    /** @param scopeValue 조직 단위 또는 영역 이름. ALL 이면 null */
    public record Scope(ScopeType scopeType, String scopeValue) {
    }

    /** @param count 그 주에 마감이었는데 마감일까지 완료되지 않은 할 일 수 */
    public record TrendWeek(LocalDate weekStart, LocalDate weekEnd, long count) {
    }

    /** @param progress 마감이 지난 할 일 중 완료 비율 × 100, 내림 (0~100, 상시 업무 제외). 마감 지난 할 일이 없으면 0 */
    public record CourseProgress(Long courseId, String name, int progress) {
    }
}
