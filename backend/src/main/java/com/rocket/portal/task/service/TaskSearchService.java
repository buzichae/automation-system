package com.rocket.portal.task.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.common.sql.SqlLike;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.ScopeSql;
import com.rocket.portal.security.TaskActionPolicy;
import com.rocket.portal.security.TaskActionPolicy.TaskFacts;
import com.rocket.portal.security.TaskScopePolicy;
import com.rocket.portal.security.TaskScopePolicy.Access;
import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.task.dto.TaskResponse;
import com.rocket.portal.task.entity.TaskDisplayStatus;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.template.entity.TaskTemplate;
import com.rocket.portal.template.repository.TaskTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 할 일 목록 (02-tasks.md GET /api/tasks/my, GET /api/tasks). 필터·상태·정렬·페이지를 모두 SQL 에서 처리한다.
 * <p>
 * 화면 상태(status)는 {@link TaskStatusCalculator} 와 같은 규칙을 SQL CASE 로 계산한다
 * (임박·7일 안 경계 날짜를 계산기에서 받아 넘김) → status 필터와 페이지가 맞는다.
 */
@Service
@RequiredArgsConstructor
public class TaskSearchService {

    static final int MAX_PAGE_SIZE = 100;

    /**
     * 정렬 이름 → 열. 상시 업무는 언제나 맨 뒤.
     * 이름은 ICU 정렬로 비교한다 (DB 기본 en_US.utf8 은 공백이 낀 한글 이름을 가나다순으로 놓지 않음)
     */
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "dueDate", "due_date",
            "name", "name COLLATE \"und-x-icu\"",
            "courseName", "course_name COLLATE \"und-x-icu\"");

    private final TaskStatusService statusService;
    private final TaskAssigneeReader assigneeReader;
    private final TaskTemplateRepository templates;
    private final JdbcClient jdbc;

    /** 목록 필터 (모두 선택) */
    public record Filter(String business, String status, Long courseId, String stage, LocalDate from, LocalDate to,
                         Boolean done, String q, int page, int size, String sort) {
    }

    /** 내 할 일 범위. area: 내가 담당인 할 일 / all: 맡은 과정의 모든 영역 (다른 영역 열람 허용일 때만) */
    public enum MyScope {
        AREA, ALL;

        static MyScope parse(String value) {
            if (value == null || value.isBlank()) {
                return AREA;
            }
            try {
                return valueOf(value.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw invalid("scope 는 area 또는 all 입니다.");
            }
        }
    }

    /**
     * 내 할 일 (19·20·24번, 운영 측 추가 답변).
     * <pre>
     * scope=area (기본) 내가 담당인 할 일 (과정 × 영역 담당자, 영역 없는 할 일은 과정 담당자 모두)
     * scope=all        맡은 과정의 모든 영역. 내 영역이 「다른 영역 열람 허용」(Y)일 때만, 아니면 area 와 같음
     * </pre>
     * 폐쇄된 조직의 과정은 담당자에게 보이지 않는다 (17번). 리더·관리자 역할도 있으면 보인다.
     *
     * @param date 상태 계산 기준일 (null 이면 오늘)
     */
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> my(CurrentUser user, LocalDate date, String scope, Filter filter) {
        StringBuilder where = new StringBuilder();
        Map<String, Object> params = new HashMap<>();
        params.put("userId", user.id());
        params.put("seesClosedOrg", seesClosedOrg(user));

        boolean all = MyScope.parse(scope) == MyScope.ALL && user.canViewOtherAreas();
        where.append(myWhere(all));
        return search(user, date, where, params, filter);
    }

    /** 리더·관리자 목록 범위. leader: 내 리더 범위 / all: 전체 (관리자만) */
    public enum ListScope {
        LEADER, ALL;

        static ListScope parse(String value) {
            if (value == null || value.isBlank()) {
                throw invalid("scope 는 필수입니다 (leader 또는 all).");
            }
            try {
                return valueOf(value.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw invalid("scope 는 leader 또는 all 입니다.");
            }
        }
    }

    static final String SCOPE_FORBIDDEN_MESSAGE = "해당 범위를 조회할 권한이 없습니다.";

    /**
     * 할 일 목록 (리더·관리자, 10·16·17번, 운영 측 추가 답변). 리더 확인 대기는 scope=leader&status=AWAITING_REVIEW.
     * <pre>
     * 리더·관리자가 아님      → 403 FORBIDDEN
     * scope=all 인데 관리자 아님 → 403 FORBIDDEN
     * scope=leader (리더)    → 리더로서 볼 수 있는 할 일 전체 (합집합, {@link com.rocket.portal.security.TaskScopePolicy} 와 같음)
     *                          · 조직 단위 리더: 자기 조직 단위의 모든 과정
     *                          · 영역 리더: 모든 조직의 자기 영역 + 같은 조직(내 소속)의 다른 영역은 보기만 (16번)
     *                          · 폐쇄된 조직의 과정 (10·15번)
     * 관리자                 → scope 와 상관없이 전체
     * </pre>
     * 「보기만」 할 일도 목록에 나온다. 확인 대기 목록에 있어도 확인하면 403 (일괄 확인에서는 failed).
     */
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> list(CurrentUser user, String scope, Filter filter) {
        if (!user.isLeader() && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, SCOPE_FORBIDDEN_MESSAGE);
        }
        ListScope listScope = ListScope.parse(scope);
        if (listScope == ListScope.ALL && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, SCOPE_FORBIDDEN_MESSAGE);
        }

        StringBuilder where = new StringBuilder(LEADER_SCOPE_SQL);
        Map<String, Object> params = new HashMap<>();
        putLeaderScopeParams(params, user);
        return search(user, null, where, params, filter);
    }

    /** 리더 범위 조건 ({@link #BASE_SQL} 뒤에 붙임). 리더 홈도 같은 조건을 쓴다. 내용은 {@link ScopeSql#LEADER_TASK_SQL} */
    static final String LEADER_SCOPE_SQL = ScopeSql.LEADER_TASK_SQL;

    static void putLeaderScopeParams(Map<String, Object> params, CurrentUser user) {
        ScopeSql.putViewerParams(params, user);
    }

    /**
     * 과정별 할 일 (03-courses.md GET /api/courses/{id}/tasks). 과정을 볼 수 있는지는 부르는 쪽에서 먼저 확인한다.
     * 과정 안에서 볼 수 있는 할 일만 ({@link ScopeSql#COURSE_TASK_SQL}): 담당자는 내 영역 할 일(다른 영역 열람 허용이면 전체),
     * 영역 리더는 다른 조직 과정이면 자기 영역 할 일만 (16번).
     *
     * @param assigneeSees 담당자 역할 + 이 과정 담당 + 폐쇄된 조직 아님 (17번)
     */
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> courseTasks(CurrentUser user, long courseId, boolean assigneeSees, Filter filter) {
        StringBuilder where = new StringBuilder(" AND t.course_id = :courseIdOf" + ScopeSql.COURSE_TASK_SQL);
        Map<String, Object> params = new HashMap<>();
        ScopeSql.putViewerParams(params, user);
        params.put("courseIdOf", courseId);
        params.put("assigneeSees", assigneeSees);
        return search(user, null, where, params, filter);
    }

    /**
     * 폐쇄된 조직 조건 (파라미터 :seesClosedOrg = {@link #seesClosedOrg}).
     * 17번: 폐쇄된 조직은 담당자에게 안 보임. 리더·관리자 역할도 있으면 보인다
     */
    static final String CLOSED_ORG_SQL = " AND (:seesClosedOrg OR NOT COALESCE(o.is_public, false))";

    static boolean seesClosedOrg(CurrentUser user) {
        return user.isLeader() || user.isAdmin();
    }

    /**
     * 내 할 일 조건 ({@link #BASE_SQL} 뒤에 붙임, 파라미터 :userId·:seesClosedOrg). 담당자 홈 집계도 같은 조건을 쓴다.
     *
     * @param all true 면 맡은 과정의 모든 영역, false 면 내가 담당인 할 일
     */
    static String myWhere(boolean all) {
        return " AND " + (all ? TaskAssignment.COURSE_ASSIGNED_SQL : TaskAssignment.ASSIGNED_SQL) + CLOSED_ORG_SQL;
    }

    /** 사업 조건. 사업을 고르지 않으면 :business 는 빈 문자열 (홈 집계처럼 SQL 을 상수로 둘 때) */
    static final String BUSINESS_OR_ALL_SQL =
            " AND (:business = '' OR c.business_id IN (SELECT id FROM business WHERE name = :business))";

    /** 사업명 조건 (파라미터 :business) */
    static final String BUSINESS_SQL = " AND c.business_id IN (SELECT id FROM business WHERE name = :business)";

    /** BASE_SQL 의 화면 상태 계산에 필요한 날짜 파라미터 */
    static void putStatusParams(Map<String, Object> params, TaskStatusCalculator calculator) {
        params.put("today", calculator.today());
        params.put("soonBefore", calculator.dueSoonBefore());
        params.put("weekUntil", calculator.dueWeekUntil());
    }

    private PageResponse<TaskResponse> search(CurrentUser user, LocalDate date, StringBuilder where, Map<String, Object> params,
                                              Filter f) {
        if (f.page() < 1) {
            throw invalid("page 는 1 이상이어야 합니다.");
        }
        if (f.size() < 1 || f.size() > MAX_PAGE_SIZE) {
            throw invalid("size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }
        if (f.from() != null && f.to() != null && f.to().isBefore(f.from())) {
            throw invalid("to 는 from 보다 빠를 수 없습니다.");
        }
        String orderBy = orderBy(f.sort());

        TaskStatusCalculator calculator = date == null ? statusService.calculator() : statusService.calculator(date);
        putStatusParams(params, calculator);

        if (f.business() != null && !f.business().isBlank()) {
            where.append(BUSINESS_SQL);
            params.put("business", f.business().strip());
        }
        if (f.courseId() != null) {
            where.append(" AND t.course_id = :courseId");
            params.put("courseId", f.courseId());
        }
        if (f.stage() != null && !f.stage().isBlank()) {
            where.append(" AND tt.stage = :stage");
            params.put("stage", f.stage().strip());
        }
        if (f.from() != null) {
            where.append(" AND t.due_date >= :from");
            params.put("from", f.from());
        }
        if (f.to() != null) {
            where.append(" AND t.due_date <= :to");
            params.put("to", f.to());
        }
        if (f.done() != null) {
            where.append(f.done() ? " AND t.status = 'DONE'" : " AND t.status = 'TODO'");
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.append(" AND lower(tt.name) LIKE :q ESCAPE '" + SqlLike.ESCAPE + "'");
            params.put("q", SqlLike.contains(f.q()));
        }

        String statusWhere = "";
        List<String> statuses = parseStatuses(f.status());
        if (!statuses.isEmpty()) {
            statusWhere = " WHERE display_status IN (:statuses)";
            params.put("statuses", statuses);
        }

        String rows = "WITH v AS (" + BASE_SQL + where + ") ";
        long total = jdbc.sql(rows + "SELECT count(*) FROM v" + statusWhere)
                .params(params).query(Long.class).single();
        List<Row> page = jdbc.sql(rows + "SELECT * FROM v" + statusWhere + " ORDER BY " + orderBy
                        + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", f.size()).param("offset", (long) (f.page() - 1) * f.size())
                .query(TaskSearchService::row).list();
        return new PageResponse<>(toResponses(user, page), f.page(), f.size(), total);
    }

    /** 할 일 한 줄과 화면 상태. 조건(WHERE ...)은 뒤에 이어 붙인다 */
    static final String BASE_SQL = """
            SELECT t.id, t.course_id, c.external_key AS course_key, c.name AS course_name, t.template_id,
                   tt.template_key, tt.name, tt.stage, a.name AS area_name, t.area_id, t.owner_id, t.cycle_no,
                   t.base_date, t.offset_days, t.calculated_date, t.due_date, t.shift_reason,
                   t.requires_leader_check, t.status = 'DONE' AS done, t.completed_at, t.reviewed_at IS NOT NULL AS reviewed,
                   t.needs_attention, tt.base_date_type = 'ALWAYS' AS always,
                   c.org_unit_id, COALESCE(o.is_public, false) AS public_org,
                   CASE WHEN tt.base_date_type = 'ALWAYS' THEN 'ALWAYS'
                        WHEN t.status = 'DONE' AND t.requires_leader_check AND t.reviewed_at IS NULL THEN 'AWAITING_REVIEW'
                        WHEN t.status = 'DONE' THEN 'DONE'
                        WHEN t.due_date IS NULL THEN 'PLANNED'
                        WHEN t.due_date < :today THEN 'OVERDUE'
                        WHEN t.due_date < :soonBefore THEN 'DUE_SOON'
                        WHEN t.due_date <= :weekUntil THEN 'DUE_WEEK'
                        ELSE 'PLANNED' END AS display_status
              FROM task t
              JOIN course c ON c.id = t.course_id
              JOIN task_template tt ON tt.id = t.template_id
              LEFT JOIN area a ON a.id = t.area_id
              LEFT JOIN org_unit o ON o.id = c.org_unit_id
             WHERE t.status <> 'OBSOLETE' AND c.deleted_at IS NULL""";

    private record Row(long id, long courseId, String courseKey, String courseName, long templateId,
                       String templateKey, String name, String stage, String area, Long areaId, Long ownerId,
                       int cycleNo,
                       LocalDate baseDate, Integer offsetDays, LocalDate rawDate, LocalDate dueDate,
                       String shiftReason, boolean reviewRequired, boolean done, boolean reviewed,
                       boolean needsAttention, boolean always, Long orgUnitId, boolean publicOrg,
                       TaskDisplayStatus status) {
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getLong("id"), rs.getLong("course_id"), rs.getString("course_key"),
                rs.getString("course_name"), rs.getLong("template_id"), rs.getString("template_key"),
                rs.getString("name"), rs.getString("stage"), rs.getString("area_name"),
                rs.getObject("area_id", Long.class), rs.getObject("owner_id", Long.class), rs.getInt("cycle_no"),
                rs.getObject("base_date", LocalDate.class), rs.getObject("offset_days", Integer.class),
                rs.getObject("calculated_date", LocalDate.class), rs.getObject("due_date", LocalDate.class),
                rs.getString("shift_reason"), rs.getBoolean("requires_leader_check"), rs.getBoolean("done"),
                rs.getBoolean("reviewed"), rs.getBoolean("needs_attention"), rs.getBoolean("always"),
                rs.getObject("org_unit_id", Long.class), rs.getBoolean("public_org"),
                TaskDisplayStatus.valueOf(rs.getString("display_status")));
    }

    /**
     * 지금 리더 확인을 할 수 있는지 (상세 permissions.canConfirm 과 같은 판정).
     * 영역 리더가 「보기만」 하는 같은 조직 다른 영역 할 일은 확인 대기여도 false (16번)
     */
    private static boolean canConfirm(CurrentUser user, Row r) {
        return TaskActionPolicy.canConfirm(reviewAccess(user, r), facts(r));
    }

    /** 지금 확인 필요 해결 표시를 할 수 있는지 (상세 permissions.canResolveAttention 과 같은 판정, 확인 범위와 같음) */
    private static boolean canResolveAttention(CurrentUser user, Row r) {
        return r.needsAttention() && TaskActionPolicy.canResolveAttention(reviewAccess(user, r), facts(r));
    }

    private static Access reviewAccess(CurrentUser user, Row r) {
        return TaskScopePolicy.access(user,
                new TaskScopePolicy.TaskLocation(r.orgUnitId(), r.publicOrg(), r.areaId(), false));   // 담당 여부는 확인 권한과 무관
    }

    private static TaskFacts facts(Row r) {
        return new TaskFacts(r.done() ? TaskStatus.DONE : TaskStatus.TODO, r.always(), r.reviewRequired(),
                r.reviewed(), null, null, r.needsAttention());
    }

    private List<TaskResponse> toResponses(CurrentUser user, List<Row> rows) {
        Map<Long, List<String>> tags = templates.findAllById(rows.stream().map(Row::templateId).distinct().toList())
                .stream().collect(Collectors.toMap(TaskTemplate::getId,
                        t -> t.getTags() == null ? List.of() : List.copyOf(t.getTags())));
        TaskAssigneeReader.Assignees assignees = assigneeReader.load(rows.stream().map(Row::courseId).distinct().toList());
        Function<Long, TaskPerson> owners = assigneeReader.people(rows.stream().map(Row::ownerId).toList());
        return rows.stream().map(r -> new TaskResponse(r.id(), r.courseId(), r.courseKey(), r.courseName(),
                r.templateKey(), r.name(), r.stage(), r.area(), tags.getOrDefault(r.templateId(), List.of()),
                r.cycleNo(), r.baseDate(), r.offsetDays(), r.rawDate(), r.dueDate(), r.shiftReason(), r.status(),
                r.reviewRequired(), r.done(), r.reviewed(), r.needsAttention(), canConfirm(user, r),
                canResolveAttention(user, r), assignees.of(r.courseId(), r.areaId()), owners.apply(r.ownerId()))).toList();
    }

    /** "OVERDUE,DUE_SOON" → 목록. 모르는 값이면 400 */
    private static List<String> parseStatuses(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        Map<String, TaskDisplayStatus> known = Arrays.stream(TaskDisplayStatus.values())
                .collect(Collectors.toMap(Enum::name, Function.identity()));
        return Arrays.stream(value.split(",")).map(String::strip).filter(s -> !s.isEmpty())
                .map(s -> {
                    TaskDisplayStatus st = known.get(s.toUpperCase(Locale.ROOT));
                    if (st == null) {
                        throw invalid("모르는 status 입니다: " + s);
                    }
                    return st.name();
                }).distinct().toList();
    }

    /** "dueDate,asc" → ORDER BY 절. 상시 업무는 언제나 맨 뒤, 같은 값이면 ID 순 */
    private static String orderBy(String sort) {
        String[] parts = (sort == null || sort.isBlank() ? "dueDate,asc" : sort).split(",");
        String column = SORT_COLUMNS.get(parts[0].strip());
        String direction = parts.length > 1 ? parts[1].strip().toLowerCase(Locale.ROOT) : "asc";
        if (column == null || parts.length > 2 || !(direction.equals("asc") || direction.equals("desc"))) {
            throw invalid("sort 는 " + String.join("·", SORT_COLUMNS.keySet()) + " 와 asc·desc 입니다 (예: dueDate,asc).");
        }
        return "always, " + column + " " + direction + " NULLS LAST, id";
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
