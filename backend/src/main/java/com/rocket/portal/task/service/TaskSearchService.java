package com.rocket.portal.task.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.common.sql.SqlLike;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.task.dto.TaskResponse;
import com.rocket.portal.task.entity.TaskDisplayStatus;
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
 * 할 일 목록 (02-tasks.md GET /api/tasks/my). 필터·상태·정렬·페이지를 모두 SQL 에서 처리한다.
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

        boolean all = MyScope.parse(scope) == MyScope.ALL && user.canViewOtherAreas();
        where.append(" AND ").append(all ? TaskAssignment.COURSE_ASSIGNED_SQL : TaskAssignment.ASSIGNED_SQL);
        if (!user.isLeader() && !user.isAdmin()) {
            where.append(" AND NOT COALESCE(o.is_public, false)");
        }
        return search(date, where, params, filter);
    }

    private PageResponse<TaskResponse> search(LocalDate date, StringBuilder where, Map<String, Object> params,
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
        params.put("today", calculator.today());
        params.put("soonBefore", calculator.dueSoonBefore());
        params.put("weekUntil", calculator.dueWeekUntil());

        if (f.business() != null && !f.business().isBlank()) {
            where.append(" AND c.business_id IN (SELECT id FROM business WHERE name = :business)");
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
        return new PageResponse<>(toResponses(page), f.page(), f.size(), total);
    }

    /** 할 일 한 줄과 화면 상태. 조건(WHERE ...)은 뒤에 이어 붙인다 */
    private static final String BASE_SQL = """
            SELECT t.id, t.course_id, c.external_key AS course_key, c.name AS course_name, t.template_id,
                   tt.template_key, tt.name, tt.stage, a.name AS area_name, t.area_id, t.cycle_no,
                   t.base_date, t.offset_days, t.calculated_date, t.due_date, t.shift_reason,
                   t.requires_leader_check, t.status = 'DONE' AS done, t.reviewed_at IS NOT NULL AS reviewed,
                   t.needs_attention, tt.base_date_type = 'ALWAYS' AS always,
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
                       String templateKey, String name, String stage, String area, Long areaId, int cycleNo,
                       LocalDate baseDate, Integer offsetDays, LocalDate rawDate, LocalDate dueDate,
                       String shiftReason, boolean reviewRequired, boolean done, boolean reviewed,
                       boolean needsAttention, TaskDisplayStatus status) {
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getLong("id"), rs.getLong("course_id"), rs.getString("course_key"),
                rs.getString("course_name"), rs.getLong("template_id"), rs.getString("template_key"),
                rs.getString("name"), rs.getString("stage"), rs.getString("area_name"),
                rs.getObject("area_id", Long.class), rs.getInt("cycle_no"),
                rs.getObject("base_date", LocalDate.class), rs.getObject("offset_days", Integer.class),
                rs.getObject("calculated_date", LocalDate.class), rs.getObject("due_date", LocalDate.class),
                rs.getString("shift_reason"), rs.getBoolean("requires_leader_check"), rs.getBoolean("done"),
                rs.getBoolean("reviewed"), rs.getBoolean("needs_attention"),
                TaskDisplayStatus.valueOf(rs.getString("display_status")));
    }

    private List<TaskResponse> toResponses(List<Row> rows) {
        Map<Long, List<String>> tags = templates.findAllById(rows.stream().map(Row::templateId).distinct().toList())
                .stream().collect(Collectors.toMap(TaskTemplate::getId,
                        t -> t.getTags() == null ? List.of() : List.copyOf(t.getTags())));
        TaskAssigneeReader.Assignees assignees = assigneeReader.load(rows.stream().map(Row::courseId).distinct().toList());
        return rows.stream().map(r -> new TaskResponse(r.id(), r.courseId(), r.courseKey(), r.courseName(),
                r.templateKey(), r.name(), r.stage(), r.area(), tags.getOrDefault(r.templateId(), List.of()),
                r.cycleNo(), r.baseDate(), r.offsetDays(), r.rawDate(), r.dueDate(), r.shiftReason(), r.status(),
                r.reviewRequired(), r.done(), r.reviewed(), r.needsAttention(),
                assignees.of(r.courseId(), r.areaId()))).toList();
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
