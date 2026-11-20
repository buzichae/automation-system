package com.rocket.portal.course.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.course.dto.CourseCreateRequest;
import com.rocket.portal.course.dto.CourseCreateResponse;
import com.rocket.portal.course.dto.CourseDeleteResponse;
import com.rocket.portal.course.dto.CourseResponse;
import com.rocket.portal.course.dto.CourseUpdateRequest;
import com.rocket.portal.course.dto.CourseUpdateResponse;
import com.rocket.portal.course.dto.ReschedulePreviewRequest;
import com.rocket.portal.course.dto.ReschedulePreviewResponse;
import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.entity.CourseAreaManager;
import com.rocket.portal.course.entity.CourseScheduleHistory;
import com.rocket.portal.course.entity.CourseStatus;
import com.rocket.portal.course.repository.CourseAreaManagerRepository;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.course.repository.CourseScheduleHistoryRepository;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.Business;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.task.service.TaskGenerationService;
import com.rocket.portal.task.service.TaskAssignment;
import com.rocket.portal.task.service.TaskGenerationService.SchedulePreview;
import com.rocket.portal.task.service.TaskGenerationService.SyncResult;
import com.rocket.portal.template.entity.TaskTemplate;
import com.rocket.portal.template.repository.TaskTemplateRepository;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import com.rocket.portal.common.time.AllowedDates;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 과정 관리 (05-admin-courses.md, 기능 F03·F05·F12).
 * <pre>
 * 등록        관리자. 템플릿대로 할 일 자동 생성, 담당자 없는 영역에도 생성 (20번), 없는 이메일은 경고 후 미배정 (29번)
 * 배정 변경    관리자·리더(자기 범위). 미완료 할 일은 새 담당자에게 넘어가고 완료 기록은 그대로 (19번, 13번)
 * 일정 변경    관리자. 미완료만 재계산, 완료는 그대로, 주기가 어긋나면 확인 필요, 이력 1건 (26번, C01)
 * 삭제·복원    관리자. 처리 기록이 있으면 보관(복원 가능), 없으면 실제 삭제 (22·28번)
 * </pre>
 */
@Service
@RequiredArgsConstructor
public class CourseService {

    private static final String AUDIT_TARGET = "COURSE";
    private static final int MAX_PAGE_SIZE = 100;
    private static final char LIKE_ESCAPE = '!';
    /** 정렬할 수 있는 필드 (오류 메시지용) */
    private static final List<String> SORT_FIELDS = List.of("startDate", "endDate", "name", "externalKey", "id");

    private final CourseRepository courses;
    private final CourseAreaManagerRepository managers;
    private final CourseScheduleHistoryRepository histories;
    private final BusinessRepository businesses;
    private final OrgUnitRepository orgUnits;
    private final AreaRepository areas;
    private final AppUserRepository users;
    private final TaskTemplateRepository templates;
    private final TaskGenerationService taskGeneration;
    private final TaskAssignment taskAssignment;
    private final CourseViewAssembler assembler;
    private final AuditLogger audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    // ------------------------------------------------------------------ 목록

    /**
     * 관리용 과정 목록. 거르기·정렬·페이지는 SQL 로 과정 ID 만 고르고, 화면 값은 {@link CourseViewAssembler} 가 채운다.
     *
     * @param sort 「필드,방향」 (startDate,desc 기본). 필드: startDate endDate name externalKey id
     */
    @Transactional(readOnly = true)
    public PageResponse<CourseResponse> list(CurrentUser user, String business, CourseStatus status, boolean warning,
                                             String q, int page, int size, String sort, boolean archived) {
        RolePolicy.requireAdmin(user);
        if (page < 1) {
            throw invalid("page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw invalid("size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }

        StringBuilder where = new StringBuilder(archived ? "c.deleted_at IS NOT NULL" : "c.deleted_at IS NULL");
        Map<String, Object> params = new HashMap<>();
        LocalDate today = LocalDate.now(clock);
        if (business != null && !business.isBlank()) {
            where.append(" AND c.business_id IN (SELECT id FROM business WHERE name = :business)");
            params.put("business", business.strip());
        }
        if (status != null) {
            where.append(switch (status) {
                case UPCOMING -> " AND c.start_date > :today";
                case ONGOING -> " AND c.start_date <= :today AND c.end_date >= :today";
                case ENDED -> " AND c.end_date < :today";
            });
            params.put("today", today);
        }
        if (q != null && !q.isBlank()) {
            where.append(" AND (lower(c.name) LIKE :q ESCAPE '!' OR lower(c.external_key) LIKE :q ESCAPE '!')");
            params.put("q", "%" + escapeLike(q.strip().toLowerCase()) + "%");
        }
        if (warning) {
            where.append(" AND ").append(CourseViewAssembler.WARNING_SQL);
        }

        long total = jdbc.sql("SELECT count(*) FROM course c WHERE " + where)
                .params(params).query(Long.class).single();
        List<Long> ids = jdbc.sql("SELECT c.id FROM course c WHERE " + where
                        + " ORDER BY " + orderBy(sort) + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", size).param("offset", (long) (page - 1) * size)
                .query(Long.class).list();

        Map<Long, Course> byId = courses.findAllById(ids).stream()
                .collect(Collectors.toMap(Course::getId, Function.identity()));
        List<Course> ordered = ids.stream().map(byId::get).toList();
        return new PageResponse<>(assembler.toResponses(ordered), page, size, total);
    }

    // ------------------------------------------------------------------ 등록

    @Transactional
    public CourseCreateResponse create(CurrentUser user, CourseCreateRequest req) {
        RolePolicy.requireAdmin(user);
        String externalKey = req.externalKey().strip();
        requirePeriod(req.startDate(), req.endDate());
        Business business = businesses.findFirstByNameOrderById(req.business().strip())
                .orElseThrow(() -> invalid("없는 사업입니다: " + req.business()));
        OrgUnit orgUnit = orgUnits.findByName(req.orgUnit().strip())
                .orElseThrow(() -> invalid("없는 조직 단위입니다: " + req.orgUnit()));
        Map<Area, List<String>> assignees = parseAssignees(req.assignees());

        // 외부 키는 시스템 전체에서 유일. 보관된 과정의 키면 복원을 안내 (명세서 Errors)
        courses.findByExternalKey(externalKey).ifPresent(existing -> {
            throw new BusinessException(existing.isDeleted() ? ErrorCode.EXTERNAL_KEY_ARCHIVED
                    : ErrorCode.EXTERNAL_KEY_DUPLICATE);
        });

        Course course = courses.saveAndFlush(Course.create(business.getId(), externalKey, req.name().strip(),
                req.startDate(), req.endDate(), req.capacity(), orgUnit.getId()));
        Map<String, List<String>> after = new LinkedHashMap<>();
        Map<String, Long> userIds = userIdsByEmail(assignees);
        for (Map.Entry<Area, List<String>> e : assignees.entrySet()) {
            for (String email : e.getValue()) {
                managers.save(CourseAreaManager.create(course.getId(), e.getKey().getId(), email, userIds.get(email)));
            }
            after.put(e.getKey().getName(), e.getValue());
        }
        managers.flush();

        // 20번: 담당자가 없는 영역에도 할 일은 만든다
        int created = taskGeneration.generateForNewCourse(course.getId());

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("externalKey", externalKey);
        changes.put("startDate", course.getStartDate().toString());
        changes.put("endDate", course.getEndDate().toString());
        changes.put("assignees", after);
        changes.put("createdTasks", created);
        audit.log(AuditAction.COURSE_CREATE, AUDIT_TARGET, course.getId(), user.id(), changes);
        return new CourseCreateResponse(assembler.toResponse(course), created);
    }

    // ------------------------------------------------------------------ 일정·배정 변경

    @Transactional
    public CourseUpdateResponse update(CurrentUser user, Long id, CourseUpdateRequest req) {
        boolean scheduleRequested = req.startDate() != null || req.endDate() != null;
        boolean assigneesRequested = req.assignees() != null;
        // 리더는 배정만 바꿀 수 있다. 일정 변경은 관리자만 (명세서 권한)
        if (scheduleRequested && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "변경 권한이 없습니다.");
        }
        Course course = findLiveCourse(id);
        if (!scheduleRequested && !assigneesRequested) {
            throw invalid("바꿀 항목(startDate, endDate, assignees)을 입력해 주세요.");
        }

        Map<Area, List<String>> assignees = Map.of();
        if (assigneesRequested) {
            assignees = parseAssignees(req.assignees());
            RolePolicy.requireCanAssign(user, course.getOrgUnitId(),
                    assignees.keySet().stream().map(Area::getId).toList());
        }
        LocalDate newStart = req.startDate() != null ? req.startDate() : course.getStartDate();
        LocalDate newEnd = req.endDate() != null ? req.endDate() : course.getEndDate();
        if (scheduleRequested) {
            requirePeriod(newStart, newEnd);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        if (assigneesRequested) {
            replaceAssignees(user, course, assignees);
        }

        SyncResult result = SyncResult.EMPTY;
        if (scheduleRequested && (!newStart.equals(course.getStartDate()) || !newEnd.equals(course.getEndDate()))) {
            result = reschedule(user, course, newStart, newEnd, now);
        }
        return new CourseUpdateResponse(assembler.toResponse(course), result.recalculated(), result.keptDone(),
                result.flagged());
    }

    /** 일정을 바꾸면 마감이 어떻게 달라지는지. 저장하지 않는다 */
    @Transactional(readOnly = true)
    public ReschedulePreviewResponse previewReschedule(CurrentUser user, Long id, ReschedulePreviewRequest req) {
        RolePolicy.requireAdmin(user);
        Course course = findLiveCourse(id);
        requirePeriod(req.startDate(), req.endDate());

        SchedulePreview preview = taskGeneration.previewSchedule(course, req.startDate(), req.endDate());
        Map<Long, String> names = templates.findAllById(preview.recalculated().stream()
                        .map(TaskGenerationService.PreviewItem::templateId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(TaskTemplate::getId, TaskTemplate::getName));
        List<ReschedulePreviewResponse.Item> items = preview.recalculated().stream()
                .map(i -> new ReschedulePreviewResponse.Item(i.taskId(), names.get(i.templateId()), i.cycleNo(),
                        i.beforeDueDate(), i.afterDueDate(), i.change()))
                .toList();
        return new ReschedulePreviewResponse(items, items.size(), preview.keptDone(), preview.needsAttention());
    }

    /**
     * 보낸 영역만 그 목록으로 바꾼다 (보내지 않은 영역은 그대로). 이미 있는 담당자는 그대로 두고 빠진 사람만 지운다.
     * 할 일에는 담당자 칸이 없어서, 미완료 할 일은 이것만으로 새 담당자에게 넘어간다 (19번)
     */
    private void replaceAssignees(CurrentUser user, Course course, Map<Area, List<String>> requested) {
        List<CourseAreaManager> current = managers.findByCourseIdOrderById(course.getId());
        Map<String, Long> userIds = userIdsByEmail(requested);
        Map<String, Object> changed = new LinkedHashMap<>();

        for (Map.Entry<Area, List<String>> e : requested.entrySet()) {
            Long areaId = e.getKey().getId();
            List<CourseAreaManager> inArea = current.stream().filter(m -> m.getAreaId().equals(areaId)).toList();
            List<String> before = inArea.stream().map(CourseAreaManager::getEmail).toList();
            List<String> after = e.getValue();
            if (Set.copyOf(before).equals(Set.copyOf(after))) {
                continue;
            }
            managers.deleteAll(inArea.stream().filter(m -> !after.contains(m.getEmail())).toList());
            for (String email : after) {
                if (!before.contains(email)) {
                    managers.save(CourseAreaManager.create(course.getId(), areaId, email, userIds.get(email)));
                }
            }
            changed.put(e.getKey().getName(), Map.of("before", before, "after", after));
        }
        managers.flush();
        if (!changed.isEmpty()) {
            taskAssignment.releaseOwnersNotAssigned(course.getId());   // 과정에서 빠진 사람이 맡은 공통 업무
        }

        if (!changed.isEmpty()) {
            audit.log(AuditAction.COURSE_ASSIGNEES_CHANGE, AUDIT_TARGET, course.getId(), user.id(),
                    Map.of("areas", changed));
        }
    }

    /** 일정 변경 → 할 일 재계산 → 이력 1건 (C01) + 감사 로그 */
    private SyncResult reschedule(CurrentUser user, Course course, LocalDate newStart, LocalDate newEnd,
                                  OffsetDateTime now) {
        LocalDate oldStart = course.getStartDate();
        LocalDate oldEnd = course.getEndDate();
        course.reschedule(newStart, newEnd, now);
        courses.flush();

        SyncResult result = taskGeneration.syncSchedule(course);
        histories.save(CourseScheduleHistory.manual(course.getId(), oldStart, oldEnd, newStart, newEnd,
                result.keptDone(), result.recalculated(), user.id(), now));

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("before", Map.of("startDate", oldStart.toString(), "endDate", oldEnd.toString()));
        changes.put("after", Map.of("startDate", newStart.toString(), "endDate", newEnd.toString()));
        changes.put("recalculatedCount", result.recalculated());
        changes.put("keptDoneCount", result.keptDone());
        changes.put("needsAttentionCount", result.flagged());
        audit.log(AuditAction.COURSE_RESCHEDULE, AUDIT_TARGET, course.getId(), user.id(), changes);
        return result;
    }

    // ------------------------------------------------------------------ 삭제·복원

    /**
     * 과정 삭제 (질의응답 22·28번, 추가 답변). 관리자 전용.
     * 처리 기록(완료·취소·확인·메모)이 하나라도 있으면 보관: 할 일·처리 기록은 지우지 않고 목록·상세·알림 대상에서 빠진다.
     * 처리 기록이 없으면 실제 삭제: 할 일·담당 배정·일정 이력·알림은 DB 의 ON DELETE CASCADE 로 함께 지워진다.
     * 이미 보관된 과정은 404 (보관 목록에서 복원만 가능). 어느 쪽이든 감사 로그 1건.
     */
    @Transactional
    public CourseDeleteResponse delete(CurrentUser user, Long id) {
        RolePolicy.requireAdmin(user);
        Course course = findLiveCourse(id);
        boolean hasLogs = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM completion_log l JOIN task t ON t.id = l.task_id
                                        WHERE t.course_id = :courseId)""")
                .param("courseId", course.getId())
                .query(Boolean.class).single();

        CourseDeleteResponse.Result result;
        if (hasLogs) {
            course.archive(user.id(), OffsetDateTime.now(clock));
            result = CourseDeleteResponse.Result.ARCHIVED;
        } else {
            courses.delete(course);
            courses.flush();
            result = CourseDeleteResponse.Result.DELETED;
        }

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("externalKey", course.getExternalKey());
        changes.put("name", course.getName());
        changes.put("result", result.name());
        audit.log(AuditAction.COURSE_DELETE, AUDIT_TARGET, course.getId(), user.id(), changes);
        return new CourseDeleteResponse(course.getId(), result);
    }

    /**
     * 보관한 과정 복원 (질의응답 28번). 관리자 전용.
     * 할 일·처리 기록은 보관 전 그대로 두고 다시 계산하지 않는다. 보관 동안 지난 마감은 복원 후 기한 지남으로 보인다.
     */
    @Transactional
    public CourseResponse restore(CurrentUser user, Long id) {
        RolePolicy.requireAdmin(user);
        Course course = courses.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "과정을 찾을 수 없습니다."));
        if (!course.isDeleted()) {
            throw new BusinessException(ErrorCode.COURSE_NOT_ARCHIVED);
        }
        course.restore(OffsetDateTime.now(clock));
        courses.flush();

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("externalKey", course.getExternalKey());
        changes.put("name", course.getName());
        audit.log(AuditAction.COURSE_RESTORE, AUDIT_TARGET, course.getId(), user.id(), changes);
        return assembler.toResponse(course);
    }

    // ------------------------------------------------------------------ 도우미

    /**
     * TODO(확인 필요): 보관된 과정의 변경은 명세서에 없다 → 찾을 수 없음으로 처리 (복원 후 변경)
     */
    private Course findLiveCourse(Long id) {
        return courses.findById(id).filter(c -> !c.isDeleted())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "과정을 찾을 수 없습니다."));
    }

    /** 영역 이름 → 이메일(소문자, 중복 제거). 없는 영역이나 이메일 형식이 아니면 400 */
    private Map<Area, List<String>> parseAssignees(Map<String, List<String>> raw) {
        if (raw == null) {
            return Map.of();
        }
        Map<Area, List<String>> result = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : raw.entrySet()) {
            Area area = areas.findByName(e.getKey().strip())
                    .filter(Area::isActive)
                    .orElseThrow(() -> invalid("없는 영역입니다: " + e.getKey()));
            Set<String> emails = new LinkedHashSet<>();
            for (String email : e.getValue() == null ? List.<String>of() : e.getValue()) {
                // JSON 배열 안의 null 도 들어올 수 있다 → 빈 문자열로 보고 형식 오류(400)
                String normalized = Objects.toString(email, "").strip().toLowerCase();
                if (normalized.length() > 255 || !normalized.matches("[^@\\s]+@[^@\\s]+")) {
                    throw invalid("이메일 형식이 아닙니다: " + email);
                }
                emails.add(normalized);
            }
            result.put(area, List.copyOf(emails));
        }
        return result;
    }

    /** 시스템에 있는 사람만 연결 (29번: 없는 이메일은 user_id 없이 저장, 가입 승인 때 연결) */
    private Map<String, Long> userIdsByEmail(Map<Area, List<String>> assignees) {
        Set<String> emails = assignees.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        if (emails.isEmpty()) {
            return Map.of();
        }
        return users.findByEmailIn(emails).stream().collect(Collectors.toMap(AppUser::getEmail, AppUser::getId));
    }

    /** 날짜 범위(2000~2100, {@link AllowedDates}) → 종료일이 시작일보다 빠름 순서로 검사 */
    private static void requirePeriod(LocalDate start, LocalDate end) {
        AllowedDates.require(start, "시작일");
        AllowedDates.require(end, "종료일");
        if (end.isBefore(start)) {
            throw invalid("종료일이 시작일보다 빠릅니다.");
        }
    }

    /**
     * 과정 목록 정렬 (관리용·일반 목록 같이 씀). 「필드,방향」 → ORDER BY 절.
     * ORDER BY 는 파라미터로 넘길 수 없어서, 사용자 입력은 아래 고정 문자열 중 하나를 고르는 데만 쓴다.
     * 이름은 ICU 정렬로 비교한다 (DB 기본 en_US.utf8 은 공백이 낀 한글 이름을 가나다순으로 놓지 않음)
     */
    static String orderBy(String sort) {
        String[] parts = (sort == null || sort.isBlank() ? "startDate,desc" : sort).split(",");
        String direction = parts.length > 1 ? parts[1].strip().toLowerCase(Locale.ROOT) : "asc";
        if (parts.length > 2 || !(direction.equals("asc") || direction.equals("desc"))) {
            throw invalidSort();
        }
        boolean desc = direction.equals("desc");
        return switch (parts[0].strip()) {
            case "startDate" -> desc ? "c.start_date DESC, c.id DESC" : "c.start_date ASC, c.id ASC";
            case "endDate" -> desc ? "c.end_date DESC, c.id DESC" : "c.end_date ASC, c.id ASC";
            case "name" -> desc ? "c.name COLLATE \"und-x-icu\" DESC, c.id DESC"
                    : "c.name COLLATE \"und-x-icu\" ASC, c.id ASC";
            case "externalKey" -> desc ? "c.external_key DESC, c.id DESC" : "c.external_key ASC, c.id ASC";
            case "id" -> desc ? "c.id DESC" : "c.id ASC";
            default -> throw invalidSort();
        };
    }

    private static BusinessException invalidSort() {
        return invalid("정렬은 「필드,asc|desc」 형식입니다. 필드: " + String.join(", ", SORT_FIELDS));
    }

    private static String escapeLike(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (ch == LIKE_ESCAPE || ch == '%' || ch == '_') {
                b.append(LIKE_ESCAPE);
            }
            b.append(ch);
        }
        return b.toString();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, message);
    }
}
