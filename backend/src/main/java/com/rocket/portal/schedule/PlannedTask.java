package com.rocket.portal.schedule;

import java.time.LocalDate;

/**
 * 만들어질 할 일 하나 (task 행에 들어갈 계산 값).
 * 상시 업무는 날짜·오프셋 관련 값이 모두 null 이다.
 *
 * @param templateId          task.template_id
 * @param areaId              task.area_id (템플릿의 영역)
 * @param cycleNo             월 주기 할 일은 1부터, 그 외 0
 * @param cycleStartDate      월 주기 시작일 (월 주기 할 일만)
 * @param cycleEndDate        월 주기 종료일 (월 주기 할 일만, 당기지 않은 날)
 * @param baseDate            기준일 (시작일 / 종료일 / 월 주기 종료일)
 * @param offsetDays          기준일에 더한 달력 일수
 * @param calculatedDate      계산일 = 기준일 + 오프셋
 * @param dueDate             마감일 (영업일로 당긴 날)
 * @param shiftReason         당긴 사유, 안 당겼으면 null
 * @param requiresLeaderCheck 리더 확인 대상 여부
 */
public record PlannedTask(
        long templateId,
        Long areaId,
        int cycleNo,
        LocalDate cycleStartDate,
        LocalDate cycleEndDate,
        LocalDate baseDate,
        Integer offsetDays,
        LocalDate calculatedDate,
        LocalDate dueDate,
        String shiftReason,
        boolean requiresLeaderCheck
) {

    /** 상시 업무 여부 (마감 없음) */
    public boolean always() {
        return dueDate == null;
    }
}
