package com.rocket.portal.course.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.common.sql.SqlLike;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.course.dto.CourseChangeResponse;
import com.rocket.portal.course.dto.CourseChangeResponse.Change;
import com.rocket.portal.course.dto.CourseResponse;
import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.entity.CourseStatus;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.ScopeSql;
import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.task.dto.TaskResponse;
import com.rocket.portal.task.service.TaskAssigneeReader;
import com.rocket.portal.task.service.TaskAssignment;
import com.rocket.portal.task.service.TaskSearchService;
import com.rocket.portal.user.entity.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 과정 조회 (03-courses.md). 볼 수 있는 과정은 {@link ScopeSql#COURSE_SQL}:
 * <pre>
 * 관리자       전체
 * 리더         폐쇄된 조직 과정(10번) + 조직 단위 리더의 자기 조직 과정 + 영역 리더의 자기 영역 할 일이 있는 모든 과정
 *              + 영역 리더 소속 조직 과정(같은 조직 다른 영역은 보기만, 16번)
 * 담당자       배정된 과정. 폐쇄된 조직의 과정은 안 보임 (17번)
 * </pre>
 * 보관(삭제)된 과정·없는 과정 → 404, 볼 수 없는 과정 → 403 OUT_OF_SCOPE (P01 「요약」)
 */
@Service
@RequiredArgsConstructor
public class CourseQueryService {

    static final String NOT_FOUND_MESSAGE = "과정을 찾을 수 없습니다.";
    static final String OUT_OF_SCOPE_MESSAGE = "담당 범위 밖의 과정입니다.";
    private static final int MAX_PAGE_SIZE = 100;

    private static final String FROM_SQL = """
            FROM course c
            LEFT JOIN org_unit o ON o.id = c.org_unit_id
            WHERE c.deleted_at IS NULL""";

    /**
     * 목록 조건. 고르지 않은 필터는 빈 문자열로 넘겨 꺼진다 → SQL 을 상수로 둘 수 있다 (사용자 값은 모두 파라미터)
     */
    private static final String LIST_WHERE_SQL = ScopeSql.COURSE_SQL
            + " AND (:business = '' OR c.business_id IN (SELECT id FROM business WHERE name = :business))"
            + " AND (:status = ''"
            + "      OR (:status = 'UPCOMING' AND c.start_date > :today)"
            + "      OR (:status = 'ONGOING' AND c.start_date <= :today AND c.end_date >= :today)"
            + "      OR (:status = 'ENDED' AND c.end_date < :today))"
            + " AND (:orgUnit = '' OR o.name = :orgUnit)"
            + " AND (:q = '' OR lower(c.name) LIKE :q ESCAPE '" + SqlLike.ESCAPE + "'"
            + "      OR lower(c.external_key) LIKE :q ESCAPE '" + SqlLike.ESCAPE + "')";

    /**
     * 정렬. ORDER BY 는 파라미터로 받을 수 없어서, 필드·방향마다 CASE 를 두고 고른 것만 값이 있게 한다 (나머지는 NULL).
     * 이름은 ICU 정렬 (DB 기본 en_US.utf8 은 공백이 낀 한글 이름을 가나다순으로 놓지 않음)
     */
    private static final String LIST_ORDER_SQL = """
             ORDER BY
               CASE WHEN :sortKey = 'startDate' AND NOT :sortDesc THEN c.start_date END ASC,
               CASE WHEN :sortKey = 'startDate' AND :sortDesc THEN c.start_date END DESC,
               CASE WHEN :sortKey = 'endDate' AND NOT :sortDesc THEN c.end_date END ASC,
               CASE WHEN :sortKey = 'endDate' AND :sortDesc THEN c.end_date END DESC,
               CASE WHEN :sortKey = 'name' AND NOT :sortDesc THEN c.name COLLATE "und-x-icu" END ASC,
               CASE WHEN :sortKey = 'name' AND :sortDesc THEN c.name COLLATE "und-x-icu" END DESC,
               CASE WHEN :sortKey = 'externalKey' AND NOT :sortDesc THEN c.external_key END ASC,
               CASE WHEN :sortKey = 'externalKey' AND :sortDesc THEN c.external_key END DESC,
               CASE WHEN NOT :sortDesc THEN c.id END ASC,
               CASE WHEN :sortDesc THEN c.id END DESC""";

    private static final String LIST_COUNT_SQL = "SELECT count(*) " + FROM_SQL + LIST_WHERE_SQL;

    private static final String LIST_SQL = "SELECT c.id " + FROM_SQL + LIST_WHERE_SQL + " " + LIST_ORDER_SQL
            + " LIMIT :limit OFFSET :offset";

    private static final List<String> SORT_FIELDS = List.of("startDate", "endDate", "name", "externalKey", "id");

    private static final String VISIBLE_ONE_SQL = "SELECT count(*) " + FROM_SQL + " AND c.id = :courseId"
            + ScopeSql.COURSE_SQL;

    private static final String CHANGES_COUNT_SQL = "SELECT count(*) FROM course_schedule_history WHERE course_id = :courseId";

    private static final String CHANGES_SQL = """
            SELECT id, changed_at, changed_by, old_start_date, old_end_date, new_start_date, new_end_date,
                   recalculated_task_count, kept_done_task_count
              FROM course_schedule_history
             WHERE course_id = :courseId
             ORDER BY changed_at DESC, id DESC
             LIMIT :limit OFFSET :offset""";

    private final CourseRepository courses;
    private final OrgUnitRepository orgUnits;
    private final CourseViewAssembler assembler;
    private final TaskSearchService taskSearch;
    private final TaskAssignment assignment;
    private final TaskAssigneeReader people;
    private final JdbcClient jdbc;
    private final Clock clock;

    /**
     * 과정 목록 (볼 수 있는 과정만).
     *
     * @param orgUnit 조직 단위 이름
     * @param q       과정명·외부 키 검색
     * @param sort    「필드,방향」 (startDate,desc 기본). 필드: startDate endDate name externalKey id
     */
    @Transactional(readOnly = true)
    public PageResponse<CourseResponse> list(CurrentUser user, String business, CourseStatus status, String orgUnit,
                                             String q, int page, int size, String sort) {
        requirePage(page, size);
        String[] parts = (sort == null || sort.isBlank() ? "startDate,desc" : sort).split(",");
        String sortKey = parts[0].strip();
        String direction = parts.length > 1 ? parts[1].strip().toLowerCase(Locale.ROOT) : "asc";
        if (!SORT_FIELDS.contains(sortKey) || parts.length > 2 || !(direction.equals("asc") || direction.equals("desc"))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "정렬은 「필드,asc|desc」 형식입니다. 필드: " + String.join(", ", SORT_FIELDS));
        }

        Map<String, Object> params = new HashMap<>();
        ScopeSql.putViewerParams(params, user);
        params.put("business", blankToEmpty(business));
        params.put("status", status == null ? "" : status.name());
        params.put("today", LocalDate.now(clock));
        params.put("orgUnit", blankToEmpty(orgUnit));
        params.put("q", q == null || q.isBlank() ? "" : SqlLike.contains(q));
        params.put("sortKey", sortKey);
        params.put("sortDesc", direction.equals("desc"));

        long total = jdbc.sql(LIST_COUNT_SQL).params(params).query(Long.class).single();
        List<Long> ids = jdbc.sql(LIST_SQL)
                .params(params).param("limit", size).param("offset", (long) (page - 1) * size)
                .query(Long.class).list();

        Map<Long, Course> byId = courses.findAllById(ids).stream()
                .collect(Collectors.toMap(Course::getId, Function.identity()));
        return new PageResponse<>(assembler.toResponses(ids.stream().map(byId::get).toList()), page, size, total);
    }

    /** 과정 상세 (P01 「요약」) */
    @Transactional(readOnly = true)
    public CourseResponse detail(CurrentUser user, long id) {
        return assembler.toResponse(loadVisible(user, id));
    }

    /** 과정 안에서 볼 수 있는 할 일 ({@link TaskSearchService#courseTasks}). 단계별 묶음은 프론트가 한다 */
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> tasks(CurrentUser user, long id, String stage, String status,
                                            int page, int size, String sort) {
        Course course = loadVisible(user, id);
        boolean publicOrg = course.getOrgUnitId() != null
                && orgUnits.findById(course.getOrgUnitId()).map(OrgUnit::isPublicOrg).orElse(false);
        boolean assigneeSees = user.hasRole(Role.ASSIGNEE) && !publicOrg
                && assignment.isCourseAssignee(course.getId(), user.id());
        return taskSearch.courseTasks(user, course.getId(), assigneeSees, new TaskSearchService.Filter(
                null, status, null, stage, null, null, null, null, page, size, sort));
    }

    /** 일정 변경 이력, 최신순 (C01, 26번) */
    @Transactional(readOnly = true)
    public PageResponse<CourseChangeResponse> changes(CurrentUser user, long id, int page, int size) {
        requirePage(page, size);
        Course course = loadVisible(user, id);
        long total = jdbc.sql(CHANGES_COUNT_SQL).param("courseId", course.getId()).query(Long.class).single();

        record Row(long id, OffsetDateTime at, Long changedBy, LocalDate oldStart, LocalDate oldEnd,
                   LocalDate newStart, LocalDate newEnd, int recalculated, int keptDone) {
        }
        List<Row> rows = jdbc.sql(CHANGES_SQL).param("courseId", course.getId())
                .param("limit", size).param("offset", (long) (page - 1) * size)
                .query((rs, n) -> new Row(rs.getLong("id"), rs.getObject("changed_at", OffsetDateTime.class),
                        rs.getObject("changed_by", Long.class),
                        rs.getObject("old_start_date", LocalDate.class), rs.getObject("old_end_date", LocalDate.class),
                        rs.getObject("new_start_date", LocalDate.class), rs.getObject("new_end_date", LocalDate.class),
                        rs.getInt("recalculated_task_count"), rs.getInt("kept_done_task_count")))
                .list();

        Function<Long, TaskPerson> person = people.people(rows.stream().map(Row::changedBy).toList());
        List<CourseChangeResponse> items = rows.stream().map(r -> {
            List<Change> changes = new ArrayList<>();
            if (!r.oldStart().equals(r.newStart())) {
                changes.add(new Change("startDate", r.oldStart().toString(), r.newStart().toString()));
            }
            if (!r.oldEnd().equals(r.newEnd())) {
                changes.add(new Change("endDate", r.oldEnd().toString(), r.newEnd().toString()));
            }
            return new CourseChangeResponse(r.id(), r.at().atZoneSameInstant(ClockConfig.KST).toOffsetDateTime(),
                    person.apply(r.changedBy()), changes, r.recalculated(), r.keptDone());
        }).toList();
        return new PageResponse<>(items, page, size, total);
    }

    /** 없거나 보관된 과정 404, 볼 수 없으면 403 */
    private Course loadVisible(CurrentUser user, long id) {
        Course course = courses.findById(id).filter(c -> !c.isDeleted())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, NOT_FOUND_MESSAGE));
        Map<String, Object> params = new HashMap<>();
        ScopeSql.putViewerParams(params, user);
        params.put("courseId", id);
        if (jdbc.sql(VISIBLE_ONE_SQL).params(params).query(Long.class).single() == 0) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, OUT_OF_SCOPE_MESSAGE);
        }
        return course;
    }

    private static String blankToEmpty(String value) {
        return value == null ? "" : value.strip();
    }

    private static void requirePage(int page, int size) {
        if (page < 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }
    }
}
