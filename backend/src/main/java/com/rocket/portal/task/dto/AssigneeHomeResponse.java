package com.rocket.portal.task.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 담당자 홈 집계 (02-tasks.md GET /api/home/assignee). counts·month·past 에서 상시 업무는 뺀다.
 *
 * @param asOf     집계 기준일 (오늘)
 * @param nextTask 오늘 이후 마감인 미완료 할 일 중 가장 빠른 것. 없으면 null
 * @param week     이번 주 월~금 5일
 */
public record AssigneeHomeResponse(
        LocalDate asOf,
        Counts counts,
        DueDone month,
        DueDone past,
        TaskResponse nextTask,
        List<WeekDay> week
) {

    /**
     * @param courses 내가 담당인 과정 중 끝나지 않은 과정 수
     */
    public record Counts(long overdue, long dueSoon, long awaitingReview, long courses) {
    }

    /** 마감 수와 그중 완료 수 */
    public record DueDone(long due, long done) {
    }

    /**
     * @param count            그날 마감인 할 일 수 (완료 포함)
     * @param hasOverdue       그날 마감 중 기한이 지난 미완료가 있는지
     * @param nonWorkingReason 공휴일·휴무일 이름, 평일이면 null
     */
    public record WeekDay(LocalDate date, long count, boolean hasOverdue, String nonWorkingReason) {
    }
}
