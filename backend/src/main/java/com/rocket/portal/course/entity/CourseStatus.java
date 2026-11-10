package com.rocket.portal.course.entity;

import java.time.LocalDate;

/** 과정 상태 (README Course.status). 저장하지 않고 오늘 날짜로 계산한다 */
public enum CourseStatus {
    /** 시작 전 */
    UPCOMING,
    /** 진행 중 (시작일·종료일 포함) */
    ONGOING,
    /** 종료 */
    ENDED;

    public static CourseStatus of(LocalDate startDate, LocalDate endDate, LocalDate today) {
        if (today.isBefore(startDate)) {
            return UPCOMING;
        }
        return today.isAfter(endDate) ? ENDED : ONGOING;
    }
}
