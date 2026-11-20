package com.rocket.portal.importer.service;

import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.entity.CourseAreaManager;
import com.rocket.portal.course.repository.CourseAreaManagerRepository;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.importer.dto.FieldChange;
import com.rocket.portal.importer.dto.ImportIssue;
import com.rocket.portal.importer.dto.ImportRowKind;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.Business;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import com.rocket.portal.common.time.AllowedDates;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 과정 CSV 줄을 지금 DB 와 비교해 추가·변경·그대로·이번 파일에 없음·오류로 나눈다 (05-admin-courses.md, 27·28·29번).
 * 저장하지 않는다. 미리보기와 적용(미리보기 뒤 바뀐 데이터 반영)이 같은 판정을 쓴다.
 * <pre>
 * 열       이름으로 읽음. external_key business name start_date end_date capacity org_unit 필수, assignee_&lt;영역 code&gt; 선택
 *          length_type 등 다른 열은 무시 (길이 구분은 서버 계산, 42번)
 * 담당자    ; 로 여러 명. 열이 있는 영역만 그 목록으로 바꾸고(빈 칸 = 담당자 없음), 열이 없는 영역은 그대로
 *          시스템에 없는 이메일은 오류가 아니라 경고 UNKNOWN_USER, 미배정으로 등록 (29번)
 * 사업      등록된 과정의 사업은 바꿀 수 없음 (할 일이 사업의 템플릿으로 만들어져 있어서) → 오류
 * </pre>
 */
@Component
@RequiredArgsConstructor
public class CourseCsvAnalyzer {

    static final String EXTERNAL_KEY = "external_key";
    static final String BUSINESS = "business";
    static final String NAME = "name";
    static final String START_DATE = "start_date";
    static final String END_DATE = "end_date";
    static final String CAPACITY = "capacity";
    static final String ORG_UNIT = "org_unit";
    static final String ASSIGNEE_PREFIX = "assignee_";
    /** 양식·필수 열 순서 */
    static final List<String> REQUIRED_COLUMNS = List.of(EXTERNAL_KEY, BUSINESS, NAME, START_DATE, END_DATE,
            CAPACITY, ORG_UNIT);

    private static final int MAX_KEY_LENGTH = 50;
    private static final int MAX_NAME_LENGTH = 200;
    private static final int MAX_EMAIL_LENGTH = 255;

    private final CourseRepository courses;
    private final CourseAreaManagerRepository managers;
    private final BusinessRepository businesses;
    private final OrgUnitRepository orgUnits;
    private final AreaRepository areas;
    private final AppUserRepository users;

    /**
     * CSV 한 줄의 원래 값 (import_job_row.raw_data).
     *
     * @param line   데이터 줄 순번 (머리글 다음 줄이 1)
     * @param values 열 이름 → 값 (앞뒤 공백 제거, 빈 칸은 null)
     */
    public record RawRow(int line, Map<String, String> values) {

        String get(String column) {
            return values.get(column);
        }
    }

    /** 적용할 때 쓰는 값 (오류 없는 줄만) */
    public record Plan(Course existing, long businessId, String externalKey, String name, LocalDate startDate,
                       LocalDate endDate, Integer capacity, Long orgUnitId, Map<Area, List<String>> assignees) {
    }

    /** 줄 하나의 판정. MISSING 은 line 0, plan null */
    public record Result(int line, String externalKey, String name, ImportRowKind kind, List<FieldChange> changes,
                         List<ImportIssue> errors, List<ImportIssue> warnings, Plan plan, Map<String, String> raw) {
    }

    /** 활성 영역 code → 영역 (양식 순서) */
    public List<Area> activeAreas() {
        return areas.findAll().stream().filter(Area::isActive)
                .sorted(Comparator.comparingInt(Area::getSortOrder).thenComparing(Area::getId))
                .toList();
    }

    /**
     * 열 확인. 필수 열이 없거나 assignee_ 뒤가 활성 영역 code 가 아니면(오타 가능성) 파일 전체 오류.
     *
     * @return 문제가 없으면 빈 값, 있으면 사람이 읽을 메시지
     */
    public Optional<String> headerProblem(Collection<String> headers) {
        List<String> missing = REQUIRED_COLUMNS.stream().filter(c -> !headers.contains(c)).toList();
        if (!missing.isEmpty()) {
            return Optional.of("필요한 열이 없습니다: " + String.join(", ", missing));
        }
        Set<String> codes = activeAreas().stream().map(Area::getCode).collect(Collectors.toSet());
        List<String> unknown = headers.stream()
                .filter(h -> h.startsWith(ASSIGNEE_PREFIX) && !codes.contains(h.substring(ASSIGNEE_PREFIX.length())))
                .toList();
        if (!unknown.isEmpty()) {
            return Optional.of("알 수 없는 담당자 열입니다: " + String.join(", ", unknown)
                    + " (assignee_ 뒤에 영역 code: " + String.join(", ", codes.stream().sorted().toList()) + ")");
        }
        return Optional.empty();
    }

    /**
     * 줄들을 판정한다. 결과는 파일 줄 순서, 그 뒤에 「이번 파일에 없음」(외부 키 순).
     * headerProblem 이 없는 열로만 부른다
     */
    public List<Result> analyze(Collection<String> headers, List<RawRow> rows) {
        Context ctx = loadContext(headers, rows);
        List<Result> results = new ArrayList<>();
        Map<String, Integer> firstLine = new HashMap<>();
        for (RawRow row : rows) {
            results.add(analyzeRow(ctx, row, firstLine));
        }

        // 28번: 이번 파일에 없는 과정은 지우지 않고 그대로 둔다 (보여주기만)
        Set<String> inFile = rows.stream().map(r -> r.get(EXTERNAL_KEY)).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        for (Course c : courses.findByDeletedAtIsNullOrderByExternalKey()) {
            if (!inFile.contains(c.getExternalKey())) {
                results.add(new Result(0, c.getExternalKey(), c.getName(), ImportRowKind.MISSING, List.of(),
                        List.of(), List.of(), null, Map.of(NAME, c.getName())));
            }
        }
        return results;
    }

    // ------------------------------------------------------------------ 줄 판정

    private Result analyzeRow(Context ctx, RawRow row, Map<String, Integer> firstLine) {
        List<ImportIssue> errors = new ArrayList<>();
        List<ImportIssue> warnings = new ArrayList<>();

        String key = row.get(EXTERNAL_KEY);
        if (key == null) {
            errors.add(issue("EXTERNAL_KEY_REQUIRED", "외부 키가 비어 있습니다."));
        } else if (key.length() > MAX_KEY_LENGTH) {
            errors.add(issue("VALUE_TOO_LONG", "외부 키는 " + MAX_KEY_LENGTH + "자 이하여야 합니다."));
        } else {
            Integer first = firstLine.putIfAbsent(key, row.line());
            if (first != null) {
                errors.add(issue("EXTERNAL_KEY_DUPLICATED", "파일 안에 같은 외부 키가 있습니다 (" + first + "줄)."));
            }
        }

        String name = row.get(NAME);
        if (name == null) {
            errors.add(issue("VALUE_REQUIRED", "과정명이 비어 있습니다."));
        } else if (name.length() > MAX_NAME_LENGTH) {
            errors.add(issue("VALUE_TOO_LONG", "과정명은 " + MAX_NAME_LENGTH + "자 이하여야 합니다."));
        }

        String businessName = row.get(BUSINESS);
        Business business = businessName == null ? null : ctx.businessByName.get(businessName);
        if (businessName == null) {
            errors.add(issue("UNKNOWN_BUSINESS", "사업이 비어 있습니다."));
        } else if (business == null) {
            errors.add(issue("UNKNOWN_BUSINESS", "없는 사업입니다 (" + businessName + ")."));
        }

        LocalDate start = date(row, START_DATE, "시작일", errors);
        LocalDate end = date(row, END_DATE, "종료일", errors);
        if (start != null && end != null && end.isBefore(start)) {
            errors.add(issue("END_BEFORE_START", "종료일이 시작일보다 빠릅니다."));
        }

        Integer capacity = null;
        String capacityText = row.get(CAPACITY);
        if (capacityText != null) {
            try {
                capacity = Integer.valueOf(capacityText);
            } catch (NumberFormatException e) {
                capacity = -1;
            }
            if (capacity < 0) {
                errors.add(issue("CAPACITY_NOT_NUMBER", "정원은 0 이상의 숫자여야 합니다 (" + capacityText + ")."));
            }
        }

        String orgUnitName = row.get(ORG_UNIT);
        OrgUnit orgUnit = orgUnitName == null ? null : ctx.orgUnitByName.get(orgUnitName);
        if (orgUnitName != null && orgUnit == null) {
            errors.add(issue("UNKNOWN_ORG_UNIT", "없는 조직 단위입니다 (" + orgUnitName + ")."));
        }

        Map<Area, List<String>> assignees = new LinkedHashMap<>();
        for (Area area : ctx.assigneeAreas) {
            List<String> emails = emails(row.get(ASSIGNEE_PREFIX + area.getCode()), errors);
            for (String email : emails) {
                if (!ctx.knownEmails.contains(email)) {
                    warnings.add(issue("UNKNOWN_USER", "시스템에 없는 이메일입니다. 미배정으로 등록됩니다 (" + email + ")."));
                }
            }
            assignees.put(area, emails);
        }

        Course existing = key == null ? null : ctx.courseByKey.get(key);
        if (existing != null && existing.isDeleted()) {
            errors.add(issue("EXTERNAL_KEY_ARCHIVED", "보관된 과정의 외부 키입니다. 먼저 복원하세요."));
        } else if (existing != null && business != null && !existing.getBusinessId().equals(business.getId())) {
            errors.add(issue("BUSINESS_CHANGED", "등록된 과정의 사업은 바꿀 수 없습니다 ("
                    + ctx.businessName(existing.getBusinessId()) + " → " + businessName + ")."));
        }

        String shownKey = key == null ? "" : key;
        String shownName = name == null ? "" : name;
        if (!errors.isEmpty()) {
            return new Result(row.line(), shownKey, shownName, ImportRowKind.ERROR, List.of(), errors, warnings,
                    null, row.values());
        }
        // 사업이 없거나 비었으면 위에서 UNKNOWN_BUSINESS 오류로 이미 돌아갔다
        Objects.requireNonNull(business, "오류가 없는 줄은 사업이 있어야 합니다");
        Plan plan = new Plan(existing, business.getId(), key, name, start, end, capacity,
                orgUnit == null ? null : orgUnit.getId(), assignees);
        if (existing == null) {
            return new Result(row.line(), shownKey, shownName, ImportRowKind.ADD, List.of(), errors, warnings,
                    plan, row.values());
        }
        List<FieldChange> changes = diff(ctx, existing, plan);
        return new Result(row.line(), shownKey, shownName,
                changes.isEmpty() ? ImportRowKind.SAME : ImportRowKind.CHANGE, changes, errors, warnings, plan,
                row.values());
    }

    /** 등록된 과정과 파일 값의 차이 (명세서 C04: 종료일만 바꾸면 변경 1) */
    private static List<FieldChange> diff(Context ctx, Course c, Plan p) {
        List<FieldChange> changes = new ArrayList<>();
        addIfChanged(changes, "name", c.getName(), p.name());
        addIfChanged(changes, "startDate", c.getStartDate().toString(), p.startDate().toString());
        addIfChanged(changes, "endDate", c.getEndDate().toString(), p.endDate().toString());
        addIfChanged(changes, "capacity", Objects.toString(c.getCapacity(), null),
                Objects.toString(p.capacity(), null));
        addIfChanged(changes, "orgUnit", ctx.orgUnitName(c.getOrgUnitId()), ctx.orgUnitName(p.orgUnitId()));
        List<CourseAreaManager> current = ctx.managersByCourse.getOrDefault(c.getId(), List.of());
        for (Map.Entry<Area, List<String>> e : p.assignees().entrySet()) {
            List<String> before = current.stream().filter(m -> m.getAreaId().equals(e.getKey().getId()))
                    .map(CourseAreaManager::getEmail).toList();
            if (!Set.copyOf(before).equals(Set.copyOf(e.getValue()))) {
                changes.add(new FieldChange(ASSIGNEE_PREFIX + e.getKey().getCode(), joinOrNull(before),
                        joinOrNull(e.getValue())));
            }
        }
        return changes;
    }

    private static void addIfChanged(List<FieldChange> changes, String field, String before, String after) {
        if (!Objects.equals(before, after)) {
            changes.add(new FieldChange(field, before, after));
        }
    }

    private static String joinOrNull(List<String> emails) {
        return emails.isEmpty() ? null : String.join(";", emails);
    }

    private static LocalDate date(RawRow row, String column, String label, List<ImportIssue> errors) {
        String value = row.get(column);
        if (value == null) {
            errors.add(issue("VALUE_REQUIRED", label + "이 비어 있습니다."));
            return null;
        }
        LocalDate date;
        try {
            date = LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            errors.add(issue("DATE_FORMAT", "날짜는 YYYY-MM-DD 형식이어야 합니다 (" + column + ": " + value + ")."));
            return null;
        }
        if (!AllowedDates.contains(date)) {   // 서버가 받는 날짜 범위 (2000~2100)
            errors.add(issue("DATE_OUT_OF_RANGE", AllowedDates.outOfRangeMessage(column, date)));
            return null;
        }
        return date;
    }

    /** ; 로 나눈 이메일 (소문자, 중복 제거). 형식이 틀리면 오류를 더하고 그 값은 뺀다 */
    private static List<String> emails(String cell, List<ImportIssue> errors) {
        if (cell == null) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String part : cell.split(";")) {
            String email = part.strip().toLowerCase();
            if (email.isEmpty()) {
                continue;
            }
            if (email.length() > MAX_EMAIL_LENGTH || !email.matches("[^@\\s]+@[^@\\s]+")) {
                errors.add(issue("INVALID_EMAIL", "이메일 형식이 아닙니다 (" + part.strip() + ")."));
                continue;
            }
            result.add(email);
        }
        return List.copyOf(result);
    }

    private static ImportIssue issue(String code, String message) {
        return new ImportIssue(code, message);
    }

    // ------------------------------------------------------------------ 비교할 DB 값 (한 번에 읽기)

    private record Context(Map<String, Business> businessByName, Map<Long, Business> businessById,
                           Map<String, OrgUnit> orgUnitByName, Map<Long, OrgUnit> orgUnitById,
                           List<Area> assigneeAreas, Map<String, Course> courseByKey,
                           Map<Long, List<CourseAreaManager>> managersByCourse, Set<String> knownEmails) {

        String businessName(Long id) {
            Business b = businessById.get(id);
            return b == null ? null : b.getName();
        }

        String orgUnitName(Long id) {
            OrgUnit o = id == null ? null : orgUnitById.get(id);
            return o == null ? null : o.getName();
        }
    }

    private Context loadContext(Collection<String> headers, List<RawRow> rows) {
        List<Business> allBusinesses = businesses.findAll().stream()
                .sorted(Comparator.comparing(Business::getId)).toList();
        Map<String, Business> businessByName = new HashMap<>();
        // business.name 은 유니크가 아니다 → 같은 이름이면 ID 가 작은 것 (과정 등록 API 와 같음)
        allBusinesses.forEach(b -> businessByName.putIfAbsent(b.getName(), b));
        List<OrgUnit> allOrgUnits = orgUnits.findAll();

        List<Area> assigneeAreas = activeAreas().stream()
                .filter(a -> headers.contains(ASSIGNEE_PREFIX + a.getCode())).toList();

        Set<String> keys = rows.stream().map(r -> r.get(EXTERNAL_KEY)).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Course> courseByKey = keys.isEmpty() ? Map.of() : courses.findByExternalKeyIn(keys).stream()
                .collect(Collectors.toMap(Course::getExternalKey, Function.identity()));
        Map<Long, List<CourseAreaManager>> managersByCourse = courseByKey.isEmpty() ? Map.of()
                : managers.findByCourseIdInOrderById(courseByKey.values().stream().map(Course::getId).toList())
                .stream().collect(Collectors.groupingBy(CourseAreaManager::getCourseId));

        Set<String> emails = new HashSet<>();
        for (RawRow row : rows) {
            for (Area area : assigneeAreas) {
                emails.addAll(emails(row.get(ASSIGNEE_PREFIX + area.getCode()), new ArrayList<>()));
            }
        }
        Set<String> knownEmails = emails.isEmpty() ? Set.of() : users.findByEmailIn(emails).stream()
                .map(AppUser::getEmail).map(String::toLowerCase).collect(Collectors.toSet());

        return new Context(businessByName,
                allBusinesses.stream().collect(Collectors.toMap(Business::getId, Function.identity())),
                allOrgUnits.stream().collect(Collectors.toMap(OrgUnit::getName, Function.identity())),
                allOrgUnits.stream().collect(Collectors.toMap(OrgUnit::getId, Function.identity())),
                assigneeAreas, courseByKey, managersByCourse, knownEmails);
    }
}
