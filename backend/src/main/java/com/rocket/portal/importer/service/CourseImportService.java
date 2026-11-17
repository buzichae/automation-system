package com.rocket.portal.importer.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.csv.CsvFormatException;
import com.rocket.portal.common.csv.CsvReader;
import com.rocket.portal.common.csv.CsvRow;
import com.rocket.portal.common.csv.CsvTable;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.entity.CourseAreaManager;
import com.rocket.portal.course.entity.CourseScheduleHistory;
import com.rocket.portal.course.repository.CourseAreaManagerRepository;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.course.repository.CourseScheduleHistoryRepository;
import com.rocket.portal.importer.dto.FieldChange;
import com.rocket.portal.importer.dto.ImportApplyResponse;
import com.rocket.portal.importer.dto.ImportCounts;
import com.rocket.portal.importer.dto.ImportJobResponse;
import com.rocket.portal.importer.dto.ImportPreviewResponse;
import com.rocket.portal.importer.dto.ImportRowKind;
import com.rocket.portal.importer.dto.ImportRowResponse;
import com.rocket.portal.importer.service.CourseCsvAnalyzer.Plan;
import com.rocket.portal.importer.service.CourseCsvAnalyzer.RawRow;
import com.rocket.portal.importer.service.CourseCsvAnalyzer.Result;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import com.rocket.portal.task.service.TaskGenerationService;
import com.rocket.portal.task.service.TaskAssignment;
import com.rocket.portal.task.service.TaskGenerationService.SyncResult;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 과정 CSV 가져오기 (05-admin-courses.md, 기능 F24, 질의응답 27·28·29번, 공통 테스트 C03~C05).
 * <pre>
 * 미리보기  파일을 판정해 작업(import_job)과 줄(import_job_row)을 남긴다. 과정·할 일은 바꾸지 않는다
 * 적용     미리보기에 오류 줄이 하나라도 있으면 422 (27번: 「오류 줄 제외 적용」 없음, 모두 고쳐서 다시 미리보기).
 *          미리보기 뒤 데이터가 바뀌었을 수 있어 저장한 원래 값으로 다시 판정해 반영한다
 *          추가 = 과정 등록과 같음(할 일 생성, 20번), 일정 변경 = C01 규칙(미완료만 재계산, 이력 source IMPORT)
 *          이번 파일에 없음은 그대로 둔다 (28번)
 * 감사 로그 가져오기 1회 1건(COURSE_IMPORT) + 추가된 과정마다 COURSE_CREATE + 바뀐 과정마다 COURSE_IMPORT_UPDATE
 * </pre>
 */
@Service
@RequiredArgsConstructor
public class CourseImportService {

    /** CSV 최대 크기 (명세서 제안 5MB) */
    static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_FILE_NAME_LENGTH = 255;
    private static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_FILE_NAME = "courses.csv";
    private static final String AUDIT_COURSE = "COURSE";
    private static final String AUDIT_IMPORT_JOB = "IMPORT_JOB";

    private final CourseCsvAnalyzer analyzer;
    private final ImportJobStore store;
    private final CourseRepository courses;
    private final CourseAreaManagerRepository managers;
    private final CourseScheduleHistoryRepository histories;
    private final AppUserRepository users;
    private final TaskGenerationService taskGeneration;
    private final TaskAssignment taskAssignment;
    private final AuditLogger audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    // ------------------------------------------------------------------ 양식

    /** 현재 활성 영역 기준 머리글 한 줄 (UTF-8 BOM, 엑셀에서 한글이 깨지지 않게) */
    @Transactional(readOnly = true)
    public byte[] template(CurrentUser user) {
        RolePolicy.requireAdmin(user);
        List<String> headers = new ArrayList<>(CourseCsvAnalyzer.REQUIRED_COLUMNS);
        analyzer.activeAreas().forEach(a -> headers.add(CourseCsvAnalyzer.ASSIGNEE_PREFIX + a.getCode()));
        return ("﻿" + String.join(",", headers) + "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ 미리보기

    /**
     * TODO(추후 논의): dryRun=false 동작은 명세서에서 「확인 필요」 → 미리보기(dryRun=true)만 받고,
     * 적용은 POST /api/admin/imports/{jobId}/apply 로만 한다 (오류 줄이 있으면 적용 불가라 미리보기를 거치게 함, 27번)
     */
    @Transactional
    public ImportPreviewResponse preview(CurrentUser user, boolean dryRun, MultipartFile file) {
        RolePolicy.requireAdmin(user);
        if (!dryRun) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "dryRun=true 로 미리보기한 뒤 POST /api/admin/imports/{jobId}/apply 로 적용하세요.");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "CSV 파일을 올려 주세요.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE, "파일이 너무 큽니다. CSV 는 5MB 까지 올릴 수 있습니다.");
        }
        String fileName = fileName(file.getOriginalFilename());
        CsvTable table = parse(fileName, readText(file));
        analyzer.headerProblem(table.headers()).ifPresent(message -> {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        });

        List<RawRow> rows = new ArrayList<>();
        for (int i = 0; i < table.rows().size(); i++) {
            CsvRow row = table.rows().get(i);
            Map<String, String> values = new LinkedHashMap<>();
            table.headers().forEach(h -> values.put(h, row.get(h)));
            rows.add(new RawRow(i + 1, values));
        }
        List<Result> results = analyzer.analyze(table.headers(), rows);
        ImportCounts counts = count(results);
        long jobId = store.createJob(fileName, user.id(), rows.size(), counts);
        store.insertRows(jobId, results);

        List<ImportRowResponse> responseRows = results.stream()
                .map(r -> new ImportRowResponse(r.kind() == ImportRowKind.MISSING ? null : r.line(),
                        r.externalKey(), r.name(), r.kind(), r.changes(), r.errors(), r.warnings()))
                .toList();
        return new ImportPreviewResponse(jobId, counts, responseRows);
    }

    // ------------------------------------------------------------------ 적용

    @Transactional
    public ImportApplyResponse apply(CurrentUser user, long jobId) {
        RolePolicy.requireAdmin(user);
        ImportJobStore.Job job = store.lockCourseJob(jobId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "가져오기 작업을 찾을 수 없습니다."));
        if (!ImportJobStore.STATUS_PREVIEW.equals(job.status())) {
            throw new BusinessException(ErrorCode.IMPORT_NOT_APPLICABLE);
        }
        if (job.errorCount() > 0) {
            throw new BusinessException(ErrorCode.IMPORT_HAS_ERRORS);
        }

        // 미리보기 뒤 바뀐 데이터(보관·사업·영역 등)가 있을 수 있어 다시 판정한다
        List<RawRow> rows = store.rawRows(jobId);
        Set<String> headers = rows.isEmpty() ? Set.of() : rows.getFirst().values().keySet();
        if (!rows.isEmpty() && analyzer.headerProblem(headers).isPresent()) {
            throw new BusinessException(ErrorCode.IMPORT_HAS_ERRORS);
        }
        List<Result> results = analyzer.analyze(headers, rows);
        ImportCounts counts = count(results);
        if (counts.error() > 0) {
            throw new BusinessException(ErrorCode.IMPORT_HAS_ERRORS);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        int added = 0;
        int changed = 0;
        int recalculated = 0;
        for (Result r : results) {
            switch (r.kind()) {
                case ADD -> {
                    create(user, jobId, r.plan());
                    added++;
                }
                case CHANGE -> {
                    recalculated += update(user, jobId, r.plan(), r.changes(), now);
                    changed++;
                }
                default -> {
                    // SAME·MISSING 은 바꾸지 않는다 (28번)
                }
            }
        }
        courses.flush();
        markImported(results, now);
        store.markApplied(jobId, now, counts);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("fileName", job.fileName());
        summary.put("added", added);
        summary.put("changed", changed);
        summary.put("same", counts.same());
        summary.put("missing", counts.missing());
        summary.put("recalculatedTasks", recalculated);
        audit.log(AuditAction.COURSE_IMPORT, AUDIT_IMPORT_JOB, jobId, user.id(), summary);
        return new ImportApplyResponse(added, changed, recalculated);
    }

    /** 추가: 과정 등록 API 와 같은 순서 (과정 → 담당자 → 할 일 생성, 20·29번) */
    private void create(CurrentUser user, long jobId, Plan p) {
        Course course = courses.saveAndFlush(Course.create(p.businessId(), p.externalKey(), p.name(),
                p.startDate(), p.endDate(), p.capacity(), p.orgUnitId()));
        Map<String, Long> userIds = userIdsByEmail(p.assignees().values().stream().flatMap(List::stream).toList());
        Map<String, List<String>> assigned = new LinkedHashMap<>();
        for (Map.Entry<Area, List<String>> e : p.assignees().entrySet()) {
            for (String email : e.getValue()) {
                managers.save(CourseAreaManager.create(course.getId(), e.getKey().getId(), email, userIds.get(email)));
            }
            assigned.put(e.getKey().getName(), e.getValue());
        }
        managers.flush();
        int createdTasks = taskGeneration.generateForNewCourse(course.getId());

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("externalKey", p.externalKey());
        changes.put("startDate", p.startDate().toString());
        changes.put("endDate", p.endDate().toString());
        changes.put("assignees", assigned);
        changes.put("createdTasks", createdTasks);
        changes.put("importJobId", jobId);
        audit.log(AuditAction.COURSE_CREATE, AUDIT_COURSE, course.getId(), user.id(), changes);
    }

    /**
     * 변경: 이름·정원·조직 → 담당자(열이 있는 영역만) → 일정(C01, 이력 source IMPORT).
     *
     * @return 다시 계산한 미완료 할 일 수
     */
    private int update(CurrentUser user, long jobId, Plan p, List<FieldChange> diff, OffsetDateTime now) {
        Course course = p.existing();
        if (!Objects.equals(course.getName(), p.name()) || !Objects.equals(course.getCapacity(), p.capacity())
                || !Objects.equals(course.getOrgUnitId(), p.orgUnitId())) {
            course.updateInfo(p.name(), p.capacity(), p.orgUnitId(), now);
        }
        replaceAssignees(course, p.assignees());

        SyncResult result = SyncResult.EMPTY;
        if (!course.getStartDate().equals(p.startDate()) || !course.getEndDate().equals(p.endDate())) {
            var oldStart = course.getStartDate();
            var oldEnd = course.getEndDate();
            course.reschedule(p.startDate(), p.endDate(), now);
            courses.flush();
            // 26번·C01: 미완료만 재계산, 완료는 그대로
            result = taskGeneration.syncSchedule(course);
            histories.save(CourseScheduleHistory.imported(course.getId(), oldStart, oldEnd, p.startDate(),
                    p.endDate(), result.keptDone(), result.recalculated(), jobId, user.id(), now));
        }

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("importJobId", jobId);
        changes.put("changes", diff);
        changes.put("recalculatedCount", result.recalculated());
        changes.put("keptDoneCount", result.keptDone());
        changes.put("needsAttentionCount", result.flagged());
        audit.log(AuditAction.COURSE_IMPORT_UPDATE, AUDIT_COURSE, course.getId(), user.id(), changes);
        return result.recalculated();
    }

    /** 열이 있는 영역만 파일의 목록으로 바꾼다. 남는 사람은 그대로, 빠진 사람만 지운다 (19번: 미완료 할 일은 새 담당자에게) */
    private void replaceAssignees(Course course, Map<Area, List<String>> requested) {
        List<CourseAreaManager> current = managers.findByCourseIdOrderById(course.getId());
        Map<String, Long> userIds = userIdsByEmail(requested.values().stream().flatMap(List::stream).toList());
        for (Map.Entry<Area, List<String>> e : requested.entrySet()) {
            Long areaId = e.getKey().getId();
            List<CourseAreaManager> inArea = current.stream().filter(m -> m.getAreaId().equals(areaId)).toList();
            List<String> before = inArea.stream().map(CourseAreaManager::getEmail).toList();
            List<String> after = e.getValue();
            managers.deleteAll(inArea.stream().filter(m -> !after.contains(m.getEmail())).toList());
            for (String email : after) {
                if (!before.contains(email)) {
                    managers.save(CourseAreaManager.create(course.getId(), areaId, email, userIds.get(email)));
                }
            }
        }
        managers.flush();
        taskAssignment.releaseOwnersNotAssigned(course.getId());   // 과정에서 빠진 사람이 맡은 공통 업무
    }

    /** 이번 파일에 있던 과정(추가·변경·그대로)의 마지막 가져오기 시각 */
    private void markImported(List<Result> results, OffsetDateTime now) {
        List<String> keys = results.stream()
                .filter(r -> r.kind() == ImportRowKind.ADD || r.kind() == ImportRowKind.CHANGE
                        || r.kind() == ImportRowKind.SAME)
                .map(Result::externalKey).toList();
        if (!keys.isEmpty()) {
            jdbc.sql("UPDATE course SET last_imported_at = :now WHERE external_key IN (:keys)")
                    .param("now", now).param("keys", keys).update();
        }
    }

    // ------------------------------------------------------------------ 기록

    @Transactional(readOnly = true)
    public PageResponse<ImportJobResponse> history(CurrentUser user, int page, int size) {
        RolePolicy.requireAdmin(user);
        if (page < 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "page 는 1 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "size 는 1~" + MAX_PAGE_SIZE + " 사이여야 합니다.");
        }
        return store.history(page, size);
    }

    // ------------------------------------------------------------------ 도우미

    /**
     * 확장자가 아니라 내용으로 확인한다 (CLAUDE.md 업로드 규칙): UTF-8 로 읽히는 글자 파일만.
     * 엑셀(xlsx, ZIP)·이진 파일·다른 인코딩(EUC-KR 등)은 지원하지 않는 형식
     */
    private static String readText(MultipartFile file) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "파일을 읽을 수 없습니다.");
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw unsupported();
        }
        if (text.indexOf('\0') >= 0) {
            throw unsupported();
        }
        return text;
    }

    private static BusinessException unsupported() {
        return new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE,
                "지원하지 않는 파일 형식입니다. UTF-8 CSV 파일을 올려 주세요.");
    }

    private static CsvTable parse(String fileName, String text) {
        try {
            return CsvReader.parse(fileName, text);
        } catch (CsvFormatException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, e.getMessage());
        }
    }

    /** 경로를 뺀 파일 이름 (기록 표시용) */
    private static String fileName(String original) {
        if (original == null || original.isBlank()) {
            return DEFAULT_FILE_NAME;
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).strip();
        if (name.isEmpty()) {
            return DEFAULT_FILE_NAME;
        }
        return name.length() > MAX_FILE_NAME_LENGTH ? name.substring(0, MAX_FILE_NAME_LENGTH) : name;
    }

    private static ImportCounts count(List<Result> results) {
        Map<ImportRowKind, Long> byKind = results.stream()
                .collect(Collectors.groupingBy(Result::kind, Collectors.counting()));
        return new ImportCounts(n(byKind, ImportRowKind.ADD), n(byKind, ImportRowKind.CHANGE),
                n(byKind, ImportRowKind.SAME), n(byKind, ImportRowKind.MISSING), n(byKind, ImportRowKind.ERROR));
    }

    private static int n(Map<ImportRowKind, Long> byKind, ImportRowKind kind) {
        return byKind.getOrDefault(kind, 0L).intValue();
    }

    /** 시스템에 있는 사람만 연결 (29번: 없는 이메일은 user_id 없이 저장, 가입 승인 때 연결) */
    private Map<String, Long> userIdsByEmail(List<String> emails) {
        if (emails.isEmpty()) {
            return Map.of();
        }
        return users.findByEmailIn(Set.copyOf(emails)).stream()
                .collect(Collectors.toMap(AppUser::getEmail, AppUser::getId));
    }
}
