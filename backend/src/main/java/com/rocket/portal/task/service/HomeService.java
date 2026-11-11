package com.rocket.portal.task.service;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.master.service.HolidayService;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.AssigneeHomeResponse;
import com.rocket.portal.task.dto.AssigneeHomeResponse.Counts;
import com.rocket.portal.task.dto.AssigneeHomeResponse.DueDone;
import com.rocket.portal.task.dto.AssigneeHomeResponse.WeekDay;
import com.rocket.portal.task.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 홈 화면 집계 (02-tasks.md GET /api/home/assignee).
 * 대상 할 일은 {@code GET /api/tasks/my} 의 기본 범위(scope=area)와 같다: 내가 담당인 할 일, 폐쇄된 조직 과정 제외(17번).
 * 상태는 목록과 같은 SQL 계산({@link TaskSearchService#BASE_SQL})을 쓴다.
 */
@Service
@RequiredArgsConstructor
public class HomeService {

    /** 사업 조건. 사업을 고르지 않으면 :business 는 빈 문자열 */
    private static final String BUSINESS_OR_ALL_SQL =
            " AND (:business = '' OR c.business_id IN (SELECT id FROM business WHERE name = :business))";

    /**
     * 담당자 홈 대상 할 일 (/my 기본 범위와 같음). SQL 은 상수로만 만들고 값은 모두 파라미터로 넘긴다
     * (파라미터 :userId·:seesClosedOrg·:business + 상태 계산 날짜)
     */
    private static final String MINE_SQL = "WITH v AS (" + TaskSearchService.BASE_SQL
            + " AND " + TaskAssignment.ASSIGNED_SQL + TaskSearchService.CLOSED_ORG_SQL + BUSINESS_OR_ALL_SQL + ") ";

    private static final String TOTALS_SQL = MINE_SQL + """
            SELECT count(*) FILTER (WHERE display_status = 'OVERDUE')         AS overdue,
                   count(*) FILTER (WHERE display_status = 'DUE_SOON')        AS due_soon,
                   count(*) FILTER (WHERE display_status = 'AWAITING_REVIEW') AS awaiting_review,
                   count(*) FILTER (WHERE NOT always AND due_date BETWEEN :monthStart AND :monthEnd) AS month_due,
                   count(*) FILTER (WHERE NOT always AND due_date BETWEEN :monthStart AND :monthEnd AND done)
                                                                             AS month_done,
                   count(*) FILTER (WHERE NOT always AND due_date < :today)          AS past_due,
                   count(*) FILTER (WHERE NOT always AND due_date < :today AND done) AS past_done
              FROM v""";

    private static final String WEEK_SQL = MINE_SQL + """
            SELECT due_date, count(*) AS cnt, bool_or(display_status = 'OVERDUE') AS has_overdue
              FROM v
             WHERE NOT always AND due_date BETWEEN :monday AND :friday
             GROUP BY due_date""";

    /** 내가 담당인 과정 중 끝나지 않은 과정 */
    private static final String COURSES_SQL = """
            SELECT count(*) FROM course c
              LEFT JOIN org_unit o ON o.id = c.org_unit_id
             WHERE c.deleted_at IS NULL AND c.end_date >= :today"""
            + " AND " + TaskAssignment.COURSE_ASSIGNED_SQL + TaskSearchService.CLOSED_ORG_SQL + BUSINESS_OR_ALL_SQL;

    private final TaskStatusService statusService;
    private final TaskSearchService searchService;
    private final HolidayService holidayService;
    private final JdbcClient jdbc;

    /**
     * 담당자 홈.
     * <pre>
     * counts.overdue·dueSoon·awaitingReview  화면 상태별 수 (상시 업무는 상태가 ALWAYS 라 자연히 빠짐)
     * counts.courses                         내가 담당인 과정 중 끝나지 않은 과정 (종료일 ≥ 오늘)
     * month                                  이번 달 1일~말일 마감 수와 그중 완료 수
     * past                                   오늘 이전 마감 수와 그중 완료 수 (처리율)
     * nextTask                               오늘 이후 마감인 미완료 중 가장 빠른 것 (기한 지남은 counts.overdue 로 따로 보여 줌)
     * week                                   이번 주 월~금. 그날 마감 수(완료 포함), 기한 지난 미완료 여부, 공휴일 이름
     * </pre>
     * TODO(추후 논의): counts.courses 를 「끝나지 않은 담당 과정」으로 셈 (명세서는 구조만 제안)
     */
    @Transactional(readOnly = true)
    public AssigneeHomeResponse assignee(CurrentUser user, String business) {
        TaskStatusCalculator calculator = statusService.calculator();
        LocalDate today = calculator.today();
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate friday = monday.plusDays(4);

        Map<String, Object> params = new HashMap<>();
        params.put("userId", user.id());
        params.put("seesClosedOrg", TaskSearchService.seesClosedOrg(user));
        TaskSearchService.putStatusParams(params, calculator);
        params.put("monthStart", today.withDayOfMonth(1));
        params.put("monthEnd", today.with(TemporalAdjusters.lastDayOfMonth()));
        params.put("monday", monday);
        params.put("friday", friday);

        boolean hasBusiness = business != null && !business.isBlank();
        params.put("business", hasBusiness ? business.strip() : "");

        record Totals(Counts counts, DueDone month, DueDone past) {
        }
        Totals totals = jdbc.sql(TOTALS_SQL)
                .params(params)
                .query((rs, n) -> new Totals(
                        new Counts(rs.getLong("overdue"), rs.getLong("due_soon"), rs.getLong("awaiting_review"), 0),
                        new DueDone(rs.getLong("month_due"), rs.getLong("month_done")),
                        new DueDone(rs.getLong("past_due"), rs.getLong("past_done"))))
                .single();

        long courses = jdbc.sql(COURSES_SQL)
                .params(params)
                .query(Long.class).single();

        // 이번 주: 그날 마감 수와 기한 지난 미완료 여부
        record Day(long count, boolean hasOverdue) {
        }
        Map<LocalDate, Day> days = new HashMap<>();
        jdbc.sql(WEEK_SQL)
                .params(params)
                .query(rs -> {
                    days.put(rs.getObject("due_date", LocalDate.class),
                            new Day(rs.getLong("cnt"), rs.getBoolean("has_overdue")));
                });
        Map<LocalDate, String> holidays = holidayService.holidays();
        List<WeekDay> week = new ArrayList<>();
        for (LocalDate d = monday; !d.isAfter(friday); d = d.plusDays(1)) {
            Day day = days.getOrDefault(d, new Day(0, false));
            week.add(new WeekDay(d, day.count(), day.hasOverdue(), holidays.get(d)));
        }

        // 다음 할 일: 내 할 일 목록에서 오늘 이후 마감인 미완료 첫 건 (마감 없는 상시 업무는 from 조건에서 빠짐)
        PageResponse<TaskResponse> next = searchService.my(user, null, null, new TaskSearchService.Filter(
                hasBusiness ? business : null, null, null, null, today, null, false, null, 1, 1, "dueDate,asc"));
        TaskResponse nextTask = next.items().isEmpty() ? null : next.items().getFirst();

        Counts c = totals.counts();
        return new AssigneeHomeResponse(today,
                new Counts(c.overdue(), c.dueSoon(), c.awaitingReview(), courses),
                totals.month(), totals.past(), nextTask, week);
    }
}
