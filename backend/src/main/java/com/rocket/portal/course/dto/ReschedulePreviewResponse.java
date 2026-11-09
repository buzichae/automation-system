package com.rocket.portal.course.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 일정 변경 미리보기 결과.
 *
 * @param recalculated        마감이 달라지는 미완료 할 일 (새로 생길 것·필요 없어질 것 포함)
 * @param needsAttentionCount 주기가 어긋나 확인 필요가 될 완료 할 일 (26번)
 */
public record ReschedulePreviewResponse(List<Item> recalculated, int recalculatedCount, int keptDoneCount,
                                        int needsAttentionCount) {

    /**
     * @param taskId        새로 생길 할 일이면 null
     * @param name          템플릿 항목 이름
     * @param cycleNo       월 주기 할 일은 1부터, 그 외 0
     * @param beforeDueDate 지금 마감 (새로 생길 할 일이면 null)
     * @param afterDueDate  바뀐 뒤 마감 (필요 없어질 할 일이면 null)
     * @param change        UPDATE / CREATE / OBSOLETE
     */
    public record Item(Long taskId, String name, int cycleNo, LocalDate beforeDueDate, LocalDate afterDueDate,
                       String change) {
    }
}
