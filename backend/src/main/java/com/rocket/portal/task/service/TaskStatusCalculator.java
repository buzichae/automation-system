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
 * <p>
 * 영업일 수 조건은 「마감일 &lt; 오늘 뒤 N+1 번째 영업일」과 같다 → 목록 SQL 은 {@link #dueSoonBefore()}
 * {@link #dueWeekUntil()} 두 날짜로 같은 상태를 계산한다 (TaskSearchService).
 */
public final class TaskStatusCalculator {

    static final int WEEK_DAYS = 7;

    private final LocalDate today;
    private final LocalDate dueSoonBefore;

    public TaskStatusCalculator(BusinessDayCalculator businessDays, LocalDate today, int dueSoonBusinessDays) {
        this.today = today;
        this.dueSoonBefore = nthBusinessDayAfter(businessDays, today, dueSoonBusinessDays + 1);
    }

    /** 상태 계산 기준일 */
    public LocalDate today() {
        return today;
    }

    /** 마감일이 이 날짜보다 빠르면(오늘 이후) 임박 */
    public LocalDate dueSoonBefore() {
        return dueSoonBefore;
    }

    /** 마감일이 이 날짜 이하면(임박 아님) 7일 안 */
    public LocalDate dueWeekUntil() {
        return today.plusDays(WEEK_DAYS);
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
        if (dueDate.isBefore(dueSoonBefore)) {
            return TaskDisplayStatus.DUE_SOON;
        }
        if (!dueDate.isAfter(dueWeekUntil())) {
            return TaskDisplayStatus.DUE_WEEK;
        }
        return TaskDisplayStatus.PLANNED;
    }

    private static LocalDate nthBusinessDayAfter(BusinessDayCalculator businessDays, LocalDate from, int n) {
        LocalDate d = from;
        int count = 0;
        while (count < n) {
            d = d.plusDays(1);
            if (businessDays.isBusinessDay(d)) {
                count++;
            }
        }
        return d;
    }
}
