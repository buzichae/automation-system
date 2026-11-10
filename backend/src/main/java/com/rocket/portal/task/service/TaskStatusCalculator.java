package com.rocket.portal.task.service;

import com.rocket.portal.schedule.BusinessDayCalculator;
import com.rocket.portal.task.entity.TaskDisplayStatus;
import com.rocket.portal.task.entity.TaskStatus;

import java.time.LocalDate;

/**
 * 화면에 보이는 할 일 상태 계산 (순수 클래스). 목록·홈·상세가 모두 이것을 쓴다.
 * <p>
 * 임박 = 오늘 다음 날부터 마감일까지의 영업일 수가 N 이하 (마감이 오늘이면 0). N 은 설정 due_soon_business_days.
 * 7일 안 = 마감일이 오늘부터 7일 이내 (달력 일수).
 */
public final class TaskStatusCalculator {

    static final int WEEK_DAYS = 7;

    private final BusinessDayCalculator businessDays;
    private final LocalDate today;
    private final int dueSoonBusinessDays;

    public TaskStatusCalculator(BusinessDayCalculator businessDays, LocalDate today, int dueSoonBusinessDays) {
        this.businessDays = businessDays;
        this.today = today;
        this.dueSoonBusinessDays = dueSoonBusinessDays;
    }

    /**
     * @param always              상시 업무 (템플릿 기준일 ALWAYS)
     * @param requiresLeaderCheck 리더 확인이 필요한 할 일
     * @param reviewed            리더 확인을 받았는지
     */
    public TaskDisplayStatus status(TaskStatus stored, boolean always, LocalDate dueDate,
                                    boolean requiresLeaderCheck, boolean reviewed) {
        if (always) {
            return TaskDisplayStatus.ALWAYS;
        }
        if (stored == TaskStatus.DONE) {
            return requiresLeaderCheck && !reviewed ? TaskDisplayStatus.AWAITING_REVIEW : TaskDisplayStatus.DONE;
        }
        if (dueDate == null) {
            return TaskDisplayStatus.PLANNED;
        }
        if (dueDate.isBefore(today)) {
            return TaskDisplayStatus.OVERDUE;
        }
        if (businessDaysUntil(dueDate) <= dueSoonBusinessDays) {
            return TaskDisplayStatus.DUE_SOON;
        }
        if (!dueDate.isAfter(today.plusDays(WEEK_DAYS))) {
            return TaskDisplayStatus.DUE_WEEK;
        }
        return TaskDisplayStatus.PLANNED;
    }

    /** 오늘 다음 날부터 마감일까지의 영업일 수. N 을 넘으면 더 세지 않는다 */
    private int businessDaysUntil(LocalDate dueDate) {
        int count = 0;
        for (LocalDate d = today.plusDays(1); !d.isAfter(dueDate) && count <= dueSoonBusinessDays; d = d.plusDays(1)) {
            if (businessDays.isBusinessDay(d)) {
                count++;
            }
        }
        return count;
    }
}
