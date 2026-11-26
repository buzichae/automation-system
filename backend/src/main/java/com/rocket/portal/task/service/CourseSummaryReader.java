package com.rocket.portal.task.service;

import com.rocket.portal.common.time.ClockConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 과정별 할 일 건수·다음 마감·마지막 처리 시각 (연동 API 요약용).
 * 상태는 화면 목록과 같은 SQL({@link TaskSearchService#BASE_SQL})로 계산해 숫자가 화면과 맞게 한다.
 * 건수는 모두 상시 업무 제외 (추가 답변), 사람 이름·메모는 읽지 않는다.
 */
@Component
@RequiredArgsConstructor
public class CourseSummaryReader {

    private final JdbcClient jdbc;
    private final TaskStatusService statusService;

    /** @param done 완료 (리더 확인 대기 포함) */
    public record Counts(int total, int done, int overdue, int dueSoon, int awaitingReview) {
        static final Counts EMPTY = new Counts(0, 0, 0, 0, 0);
    }

    public record NextDue(String title, LocalDate dueDate, LocalDate rawDate, String shiftReason) {
    }

    public record Summary(Counts counts, NextDue nextDue, OffsetDateTime lastActivityAt) {
    }

    /** 과정 ID → 요약. 할 일이 없는 과정도 0건으로 들어간다 */
    @Transactional(readOnly = true)
    public Map<Long, Summary> read(List<Long> courseIds) {
        Map<Long, Summary> result = new HashMap<>();
        if (courseIds.isEmpty()) {
            return result;
        }
        Map<String, Object> params = new HashMap<>();
        TaskSearchService.putStatusParams(params, statusService.calculator());
        params.put("ids", courseIds);
        String rows = "WITH v AS (" + TaskSearchService.BASE_SQL + " AND t.course_id IN (:ids)) ";

        Map<Long, Counts> counts = new HashMap<>();
        jdbc.sql(rows + """
                        SELECT course_id,
                               count(*) FILTER (WHERE NOT always) AS total,
                               count(*) FILTER (WHERE NOT always AND done) AS done,
                               count(*) FILTER (WHERE display_status = 'OVERDUE') AS overdue,
                               count(*) FILTER (WHERE display_status = 'DUE_SOON') AS due_soon,
                               count(*) FILTER (WHERE display_status = 'AWAITING_REVIEW') AS awaiting
                          FROM v GROUP BY course_id""")
                .params(params)
                .query((rs, n) -> counts.put(rs.getLong("course_id"), new Counts(rs.getInt("total"),
                        rs.getInt("done"), rs.getInt("overdue"), rs.getInt("due_soon"), rs.getInt("awaiting"))))
                .list();

        // 다음 마감: 오늘 이후(오늘 포함) 마감인 미완료 중 가장 빠른 것 (기한 지남은 overdue 로 따로, 홈 nextTask 와 같음)
        Map<Long, NextDue> next = new HashMap<>();
        jdbc.sql(rows + """
                        SELECT DISTINCT ON (course_id) course_id, name, due_date, calculated_date, shift_reason
                          FROM v
                         WHERE NOT always AND NOT done AND due_date >= :today
                         ORDER BY course_id, due_date, id""")
                .params(params)
                .query((rs, n) -> next.put(rs.getLong("course_id"), new NextDue(rs.getString("name"),
                        rs.getObject("due_date", LocalDate.class), rs.getObject("calculated_date", LocalDate.class),
                        rs.getString("shift_reason"))))
                .list();

        Map<Long, OffsetDateTime> last = new HashMap<>();
        jdbc.sql("""
                        SELECT t.course_id, max(cl.acted_at) AS at
                          FROM completion_log cl JOIN task t ON t.id = cl.task_id
                         WHERE t.course_id IN (:ids) GROUP BY t.course_id""")
                .param("ids", courseIds)
                .query((rs, n) -> last.put(rs.getLong("course_id"), rs.getObject("at", OffsetDateTime.class)
                        .atZoneSameInstant(ClockConfig.KST).toOffsetDateTime()))
                .list();

        for (Long id : courseIds) {
            result.put(id, new Summary(counts.getOrDefault(id, Counts.EMPTY), next.get(id), last.get(id)));
        }
        return result;
    }
}
