package com.rocket.portal.task.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RoleGrant;
import com.rocket.portal.task.dto.FeedItem;
import com.rocket.portal.task.dto.LeaderHomeResponse;
import com.rocket.portal.task.dto.LeaderHomeResponse.CourseProgress;
import com.rocket.portal.task.dto.LeaderHomeResponse.Scope;
import com.rocket.portal.task.dto.LeaderHomeResponse.TrendWeek;
import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.task.entity.CompletionAction;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 리더 홈 (02-tasks.md GET /api/home/leader, /feed). 구조는 명세서 제안.
 * 대상 할 일은 {@code GET /api/tasks?scope=leader} 와 같다 ({@link TaskSearchService#LEADER_SCOPE_SQL}):
 * 관리자는 전체, 리더는 자기 조직 + 모든 조직의 자기 영역 + 같은 조직 다른 영역(보기만) + 폐쇄된 조직 (10·16·17번).
 * SQL 은 상수로만 만들고 값은 모두 파라미터로 넘긴다.
 */
@Service
@RequiredArgsConstructor
public class LeaderHomeService {

    static final int TREND_WEEKS = 6;
    static final int DEFAULT_FEED_SIZE = 12;

    /** 리더 범위 할 일 (파라미터: 리더 범위 + :business + 상태 계산 날짜) */
    private static final String SCOPE_SQL = "WITH v AS (" + TaskSearchService.BASE_SQL
            + TaskSearchService.LEADER_SCOPE_SQL + TaskSearchService.BUSINESS_OR_ALL_SQL + ") ";

    private static final String AWAITING_REVIEW_SQL = SCOPE_SQL
            + "SELECT count(*) FROM v WHERE display_status = 'AWAITING_REVIEW'";

    /**
     * 주별 기한 지남: 그 주(월~일)에 마감이었는데 마감일까지 완료되지 않은 할 일.
     * 지금 미완료이거나, 마감일 다음 날 이후(KST)에 완료한 것. 아직 오지 않은 마감(오늘 포함)은 세지 않는다
     */
    private static final String TREND_SQL = SCOPE_SQL + """
            SELECT date_trunc('week', due_date)::date AS week_start, count(*) AS cnt
              FROM v
             WHERE NOT always AND due_date >= :trendStart AND due_date < :today
               AND (NOT done OR (completed_at AT TIME ZONE 'Asia/Seoul')::date > due_date)
             GROUP BY 1""";

    /**
     * 끝나지 않은 과정별 진행률, 시작일 순. 과정은 범위 안 할 일(상시 제외)이 있는 과정이고,
     * 진행률은 과정 목록·상세(CourseViewAssembler)와 같은 기준: 그 과정의 마감이 지난 할 일 중 완료 비율 (상시·OBSOLETE 제외)
     */
    private static final String PROGRESS_SQL = SCOPE_SQL + """
            SELECT cp.id AS course_id, cp.name AS course_name,
                   count(tk.id) AS total, count(tk.id) FILTER (WHERE tk.status = 'DONE') AS done_count
              FROM course cp
              LEFT JOIN task tk ON tk.course_id = cp.id AND tk.status <> 'OBSOLETE'
                               AND tk.due_date IS NOT NULL AND tk.due_date < :today
             WHERE cp.end_date >= :today
               AND cp.id IN (SELECT course_id FROM v WHERE NOT always)
             GROUP BY cp.id, cp.name, cp.start_date
             ORDER BY cp.start_date, cp.id""";

    private static final String FEED_JOIN_SQL = " FROM completion_log l JOIN v ON v.id = l.task_id";

    private static final String FEED_COUNT_SQL = SCOPE_SQL + "SELECT count(*)" + FEED_JOIN_SQL;

    private static final String FEED_SQL = SCOPE_SQL + """
            SELECT l.id, l.acted_at, l.action, l.actor_id, l.actor_role, l.on_behalf_of_id, l.memo,
                   v.id AS task_id, v.name AS task_name, v.course_name""" + FEED_JOIN_SQL
            + " ORDER BY l.acted_at DESC, l.id DESC LIMIT :limit OFFSET :offset";

    private static final String PUBLIC_ORG_UNITS_SQL = "SELECT name FROM org_unit WHERE is_public ORDER BY sort_order, id";

    private final TaskStatusService statusService;
    private final TaskAssigneeReader assigneeReader;
    private final OrgUnitRepository orgUnits;
    private final AreaRepository areas;
    private final JdbcClient jdbc;

    /**
     * 리더 홈.
     * <pre>
     * scopes          내 리더 범위 이름 (관리자는 ALL)
     * publicOrgUnits  폐쇄된 조직 단위 이름
     * awaitingReview  리더 범위 확인 대기 수 (목록 scope=leader&status=AWAITING_REVIEW 의 total. 보기만 하는 건 포함)
     * overdueTrend    최근 6주(이번 주 포함, 월~일), 오래된 주부터
     * courseProgress  끝나지 않은 과정별 진행률. 과정 목록·상세의 progress 와 같은 값 (마감 지난 할 일 중 완료 비율)
     * feed            처리 기록 첫 쪽 (12건)
     * </pre>
     */
    @Transactional(readOnly = true)
    public LeaderHomeResponse leader(CurrentUser user, String business) {
        requireLeader(user);
        Map<String, Object> params = params(user, business);
        LocalDate today = (LocalDate) params.get("today");

        long awaitingReview = jdbc.sql(AWAITING_REVIEW_SQL).params(params).query(Long.class).single();

        LocalDate thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate trendStart = thisMonday.minusWeeks(TREND_WEEKS - 1);
        params.put("trendStart", trendStart);
        Map<LocalDate, Long> overdueByWeek = new HashMap<>();
        jdbc.sql(TREND_SQL).params(params).query(rs -> {
            overdueByWeek.put(rs.getObject("week_start", LocalDate.class), rs.getLong("cnt"));
        });
        List<TrendWeek> trend = new ArrayList<>();
        for (LocalDate monday = trendStart; !monday.isAfter(thisMonday); monday = monday.plusWeeks(1)) {
            trend.add(new TrendWeek(monday, monday.plusDays(6), overdueByWeek.getOrDefault(monday, 0L)));
        }

        List<CourseProgress> progress = jdbc.sql(PROGRESS_SQL).params(params)
                .query((rs, n) -> new CourseProgress(rs.getLong("course_id"), rs.getString("course_name"),
                        rs.getLong("total") == 0 ? 0 : (int) (rs.getLong("done_count") * 100 / rs.getLong("total"))))
                .list();

        return new LeaderHomeResponse(scopes(user),
                jdbc.sql(PUBLIC_ORG_UNITS_SQL).query(String.class).list(),
                awaitingReview, trend, progress,
                feed(params, 1, DEFAULT_FEED_SIZE).items());
    }

    /** 리더 범위 처리 기록, 최신순 */
    @Transactional(readOnly = true)
    public PageResponse<FeedItem> feed(CurrentUser user, String business, int page, int size) {
        requireLeader(user);
        if (page < 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > TaskSearchService.MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "size 는 1~" + TaskSearchService.MAX_PAGE_SIZE + " 사이여야 합니다.");
        }
        return feed(params(user, business), page, size);
    }

    private PageResponse<FeedItem> feed(Map<String, Object> params, int page, int size) {
        long total = jdbc.sql(FEED_COUNT_SQL).params(params).query(Long.class).single();

        record Row(long logId, OffsetDateTime at, CompletionAction action, long actorId, Role actorRole,
                   Long onBehalfOfId, String memo, long taskId, String taskName, String courseName) {
        }
        List<Row> rows = jdbc.sql(FEED_SQL).params(params)
                .param("limit", size).param("offset", (long) (page - 1) * size)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getObject("acted_at", OffsetDateTime.class),
                        CompletionAction.valueOf(rs.getString("action")), rs.getLong("actor_id"),
                        Role.valueOf(rs.getString("actor_role")), rs.getObject("on_behalf_of_id", Long.class),
                        rs.getString("memo"), rs.getLong("task_id"), rs.getString("task_name"),
                        rs.getString("course_name")))
                .list();

        List<Long> userIds = new ArrayList<>();
        for (Row r : rows) {
            userIds.add(r.actorId());
            userIds.add(r.onBehalfOfId());
        }
        Function<Long, TaskPerson> people = assigneeReader.people(userIds);
        List<FeedItem> items = rows.stream().map(r -> new FeedItem(r.logId(),
                r.at().atZoneSameInstant(ClockConfig.KST).toOffsetDateTime(), r.action(),
                people.apply(r.actorId()), r.actorRole(), people.apply(r.onBehalfOfId()),
                r.memo() == null ? "" : r.memo(),
                new FeedItem.TaskRef(r.taskId(), r.taskName(), r.courseName()))).toList();
        return new PageResponse<>(items, page, size, total);
    }

    private Map<String, Object> params(CurrentUser user, String business) {
        Map<String, Object> params = new HashMap<>();
        TaskSearchService.putLeaderScopeParams(params, user);
        TaskSearchService.putStatusParams(params, statusService.calculator());
        params.put("business", business == null ? "" : business.strip());
        return params;
    }

    /** 내 리더 범위 이름. 리더 역할의 조직 단위·영역, 관리자는 ALL */
    private List<Scope> scopes(CurrentUser user) {
        Map<Long, String> orgNames = orgUnits.findAllById(user.leaderOrgUnitIds()).stream()
                .collect(Collectors.toMap(OrgUnit::getId, OrgUnit::getName));
        Map<Long, String> areaNames = areas.findAllById(user.leaderAreaIds()).stream()
                .collect(Collectors.toMap(Area::getId, Area::getName));
        List<Scope> scopes = new ArrayList<>();
        for (RoleGrant grant : user.roles()) {
            if (grant.role() == Role.ADMIN) {
                scopes.add(new Scope(ScopeType.ALL, null));
            } else if (grant.role() == Role.LEADER && grant.scopeType() == ScopeType.ORG_UNIT) {
                scopes.add(new Scope(ScopeType.ORG_UNIT, orgNames.get(grant.scopeValue())));
            } else if (grant.role() == Role.LEADER && grant.scopeType() == ScopeType.AREA) {
                scopes.add(new Scope(ScopeType.AREA, areaNames.get(grant.scopeValue())));
            }
        }
        return scopes.stream().distinct().toList();
    }

    private static void requireLeader(CurrentUser user) {
        if (!user.isLeader() && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "리더·관리자만 볼 수 있습니다.");
        }
    }
}
