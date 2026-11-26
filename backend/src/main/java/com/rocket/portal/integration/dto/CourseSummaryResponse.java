package com.rocket.portal.integration.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 과정 할 일 요약 (연동 API). 사람 이름·메모 없이 건수와 날짜만. 건수는 모두 상시 업무 제외 (추가 답변).
 *
 * @param total          할 일 수
 * @param done           완료 수 (리더 확인 대기 포함)
 * @param overdue        기한 지남
 * @param dueSoon        마감 임박 (설정 영업일 기준, 화면 상태와 같음)
 * @param awaitingReview 완료했고 리더 확인 대기
 * @param nextDue        오늘 이후(오늘 포함) 마감인 미완료 할 일 중 가장 빠른 것. 없으면 null
 * @param lastActivityAt 그 과정 할 일의 마지막 처리 기록 시각. 없으면 null
 */
public record CourseSummaryResponse(String externalKey, int total, int done, int overdue, int dueSoon,
                                    int awaitingReview, NextDue nextDue, OffsetDateTime lastActivityAt) {

    /**
     * @param title       할 일 이름
     * @param rawDate     당기기 전 계산일
     * @param shiftReason 당긴 사유 (안 당겼으면 null)
     */
    public record NextDue(String title, LocalDate dueDate, LocalDate rawDate, String shiftReason) {
    }
}
