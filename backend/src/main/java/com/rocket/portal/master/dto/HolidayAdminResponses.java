package com.rocket.portal.master.dto;

import com.rocket.portal.master.entity.Holiday;
import com.rocket.portal.master.entity.HolidaySource;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 휴무일 관리 응답 모음 (06-admin-users-master.md /api/admin/holidays) */
public final class HolidayAdminResponses {

    private HolidayAdminResponses() {
    }

    /**
     * 휴무일 영향 미리보기.
     *
     * @param affectedTasks 이 날짜가 쉬는 날이 되면(이미 쉬는 날이면 풀리면) 마감이 바뀌는 미완료 할 일 수
     */
    public record Impact(LocalDate date, boolean holiday, int affectedTasks) {
    }

    /** 추가한 휴무일 + 마감을 다시 계산한 미완료 할 일 수 */
    public record Created(Long id, LocalDate date, String name, HolidaySource source, int recalculatedTasks) {

        public static Created of(Holiday h, int recalculated) {
            return new Created(h.getId(), h.getHolidayDate(), h.getName(), h.getSource(), recalculated);
        }
    }

    /** 삭제한 휴무일 + 풀린 뒤 마감을 다시 계산한 미완료 할 일 수 */
    public record Deleted(Long id, LocalDate date, int recalculatedTasks) {
    }

    /**
     * 공휴일 갱신 결과 (POST /api/admin/holidays/sync).
     *
     * @param result            SUCCESS (실패는 502 HOLIDAY_SYNC_FAILED)
     * @param added             새로 들어온 공휴일 수
     * @param removed           API 에서 빠져 지운 공휴일 수 (회사 휴무일은 지우지 않음)
     * @param recalculatedTasks 마감을 다시 계산한 미완료 할 일 수
     */
    public record Synced(String result, int added, int removed, OffsetDateTime ranAt, int recalculatedTasks) {
    }

    /**
     * 공휴일 갱신 상태 (scheduled_job HOLIDAY_SYNC).
     *
     * @param result        SUCCESS / FAILED, 한 번도 안 돌았으면 null
     * @param keyConfigured 공공데이터포털 API 키가 설정되어 있는지 (값은 주지 않음)
     */
    public record SyncStatus(OffsetDateTime lastRunAt, String result, String message, boolean keyConfigured) {
    }
}
