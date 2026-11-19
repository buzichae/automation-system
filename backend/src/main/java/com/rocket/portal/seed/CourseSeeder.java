package com.rocket.portal.seed;

import com.rocket.portal.common.csv.CsvLabeled;
import com.rocket.portal.common.csv.CsvReader;
import com.rocket.portal.common.csv.CsvRow;
import com.rocket.portal.common.csv.CsvTable;
import com.rocket.portal.schedule.LengthTypeCalculator;
import com.rocket.portal.task.entity.CompletionAction;
import com.rocket.portal.task.service.TaskGenerationService;
import com.rocket.portal.user.entity.Role;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 예시 데이터 2차: 과정 → 할 일 생성 → 처리 기록.
 * {@link DummyDataSeeder} 가 1차(목록·사용자·템플릿·공휴일 등)를 넣은 뒤 같은 트랜잭션 안에서 부른다.
 * <pre>
 * 03_과정/courses.csv            → course, course_area_manager
 *                                  (할 일은 TaskGenerationService 로 생성 — 과정 등록과 같은 계산)
 * 09_처리기록/completion_logs.csv → completion_log (시각 순서대로 다시 재생) + task 캐시(status, completed_*, reviewed_*)
 * </pre>
 */
@Slf4j
@Service
public class CourseSeeder {

    /** 담당자 열 이름 = assignee_ + 영역 code (열 순서는 바뀔 수 있으니 이름으로 읽음) */
    private static final String ASSIGNEE_PREFIX = "assignee_";

    private final JdbcClient jdbc;
    private final TaskGenerationService taskGeneration;
    private final Path seedRoot;

    public CourseSeeder(JdbcClient jdbc, TaskGenerationService taskGeneration, @Value("${seed.path}") String seedRoot) {
        this.jdbc = jdbc;
        this.taskGeneration = taskGeneration;
        // 문자열로 받아 직접 경로로 바꾼다 (웹 서버가 뜬 상태에서는 Path 변환이 웹 루트 기준이 되어 실패함)
        this.seedRoot = Path.of(seedRoot).toAbsolutePath().normalize();
    }

    @Transactional
    public void seed(Map<String, Integer> counts) {
        Lookup lookup = new Lookup();
        counts.put("course", seedCourses(lookup, counts));
        counts.put("completion_log", seedCompletionLogs(lookup, counts));
    }

    // ------------------------------------------------------------------ 03_과정

    private int seedCourses(Lookup lookup, Map<String, Integer> counts) {
        CsvTable t = csv("03_과정/courses.csv")
                .requireColumns("external_key", "business", "name", "start_date", "end_date", "capacity", "org_unit");
        int managers = 0;
        int unknownEmails = 0;
        int tasks = 0;
        Set<String> keys = new LinkedHashSet<>();
        checkAssigneeColumns(t, lookup);

        for (CsvRow r : t.rows()) {
            String key = r.required("external_key");
            if (!keys.add(key)) {
                throw r.error("같은 external_key 가 두 번 있습니다 (" + key + ")");
            }
            LocalDate start = r.getDate("start_date");
            LocalDate end = r.getDate("end_date");
            if (start == null || end == null) {
                throw r.error("start_date, end_date 는 비울 수 없습니다");
            }
            if (end.isBefore(start)) {
                throw r.error("종료일이 시작일보다 빠릅니다");
            }
            String orgUnit = r.get("org_unit");

            Map<String, Object> p = new HashMap<>();
            p.put("businessId", ref(lookup.business, r.required("business"), r, "business"));
            p.put("key", key);
            p.put("name", r.required("name"));
            p.put("start", start);
            p.put("end", end);
            p.put("capacity", r.getInt("capacity"));
            // 길이 구분은 서버가 계산한다. CSV length_type 열은 무시 (운영 측 추가 답변)
            p.put("lengthType", LengthTypeCalculator.of(start, end).name());
            p.put("orgUnitId", orgUnit == null ? null : ref(lookup.orgUnit, orgUnit, r, "org_unit"));
            Long courseId = jdbc.sql("""
                    INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id)
                    VALUES (:businessId, :key, :name, :start, :end, :capacity, :lengthType, :orgUnitId) RETURNING id""")
                    .params(p).query(Long.class).single();

            // 영역별 담당자. 빈 칸 = 미배정(행 없음), ';' = 공동 담당, 없는 이메일 = user_id NULL 로 남김(화면에 「등록 안 된 사람」 표시)
            for (Map.Entry<String, Long> area : lookup.areaByCode.entrySet()) {
                String column = ASSIGNEE_PREFIX + area.getKey();
                if (!t.hasColumn(column)) {
                    continue;
                }
                Set<String> emails = new LinkedHashSet<>();
                r.getList(column).forEach(e -> emails.add(normalizeEmail(e)));
                for (String email : emails) {
                    Long userId = lookup.user.get(email);
                    if (userId == null) {
                        unknownEmails++;
                        log.info("{} {}: 등록되지 않은 이메일 {} → 담당자 연결 없이 저장", key, column, email);
                    }
                    Map<String, Object> m = new HashMap<>();
                    m.put("courseId", courseId);
                    m.put("areaId", area.getValue());
                    m.put("email", email);
                    m.put("userId", userId);
                    jdbc.sql("""
                            INSERT INTO course_area_manager (course_id, area_id, email, user_id)
                            VALUES (:courseId, :areaId, :email, :userId)""").params(m).update();
                    managers++;
                }
            }
            tasks += taskGeneration.generateForNewCourse(courseId);
        }

        counts.put("course_area_manager", managers);
        counts.put("course_area_manager 미등록 이메일", unknownEmails);
        counts.put("task", tasks);
        return t.rows().size();
    }

    /** assignee_ 로 시작하는데 영역 code 와 맞지 않는 열은 오타일 가능성이 높으므로 오류 */
    private static void checkAssigneeColumns(CsvTable t, Lookup lookup) {
        for (String column : t.headers()) {
            if (column.startsWith(ASSIGNEE_PREFIX)
                    && !lookup.areaByCode.containsKey(column.substring(ASSIGNEE_PREFIX.length()))) {
                throw new IllegalStateException(
                        t.source() + ": 담당자 열의 영역 code 를 찾을 수 없습니다 (" + column + ")");
            }
        }
    }

    // ------------------------------------------------------------------ 09_처리기록

    /**
     * 처리 기록을 시각 순서대로 다시 재생한다. 기록은 그대로 넣고(append only), task 의 캐시 값만 따라 바꾼다.
     * - 완료: TODO → DONE, completed_by/at
     * - 취소: DONE → TODO, completed_*, reviewed_* 비움
     * - 확인: DONE + 리더 확인 대상 → reviewed_by/at
     * 상태가 맞지 않는 기록(완료된 할 일을 또 완료 등)이나 가리키는 할 일이 없으면 전체 오류.
     * 취소 권한(한 단계 위 역할)은 검사하지 않는다 — 더미 팩의 기록을 있는 그대로 넣는다.
     */
    private int seedCompletionLogs(Lookup lookup, Map<String, Integer> counts) {
        CsvTable t = csv("09_처리기록/completion_logs.csv")
                .requireColumns("external_key", "template_key", "cycle_no", "action", "actor", "on_behalf_of", "at", "memo");
        Map<TaskRef, TaskState> tasks = loadTasks();
        Map<Long, Role> roles = highestRoles();

        List<LogLine> lines = new ArrayList<>();
        for (CsvRow r : t.rows()) {
            Integer cycleNo = r.getInt("cycle_no");
            TaskRef ref = new TaskRef(r.required("external_key"), r.required("template_key"), cycleNo == null ? 0 : cycleNo);
            TaskState task = tasks.get(ref);
            if (task == null) {
                throw r.error("가리키는 할 일이 없습니다 " + ref.label());
            }
            Long actorId = ref(lookup.user, normalizeEmail(r.required("actor")), r, "actor");
            Role role = roles.get(actorId);
            if (role == null) {
                throw r.error("actor 에 역할이 없습니다 (" + r.required("actor") + ")");
            }
            String onBehalfOf = r.get("on_behalf_of");
            lines.add(new LogLine(r, task,
                    CsvLabeled.fromCsv(CompletionAction.class, r.required("action"), r, "action"),
                    actorId, role,
                    onBehalfOf == null ? null : ref(lookup.user, normalizeEmail(onBehalfOf), r, "on_behalf_of"),
                    parseTime(r), r.get("memo")));
        }
        // 같은 시각이면 CSV 순서 (안정 정렬)
        lines.sort(Comparator.comparing(LogLine::at));

        for (LogLine l : lines) {
            apply(l);
            Map<String, Object> p = new HashMap<>();
            p.put("taskId", l.task().id);
            p.put("action", l.action().name());
            p.put("actorId", l.actorId());
            // 처리 당시 역할. 사람마다 가장 높은 역할을 쓴다 (ADMIN > LEADER > ASSIGNEE)
            p.put("role", l.role().name());
            p.put("onBehalfOf", l.onBehalfOfId());
            p.put("at", l.at());
            p.put("memo", l.memo());
            jdbc.sql("""
                    INSERT INTO completion_log (task_id, action, actor_id, actor_role, on_behalf_of_id, acted_at, memo)
                    VALUES (:taskId, :action, :actorId, :role, :onBehalfOf, :at, :memo)""").params(p).update();
        }

        int updated = 0;
        for (TaskState s : tasks.values()) {
            if (s.touched) {
                Map<String, Object> p = new HashMap<>();
                p.put("id", s.id);
                p.put("status", s.done ? "DONE" : "TODO");
                p.put("completedBy", s.completedBy);
                p.put("completedAt", s.completedAt);
                p.put("reviewedBy", s.reviewedBy);
                p.put("reviewedAt", s.reviewedAt);
                updated += jdbc.sql("""
                        UPDATE task
                           SET status = :status, completed_by = :completedBy, completed_at = :completedAt,
                               reviewed_by = :reviewedBy, reviewed_at = :reviewedAt, updated_at = now()
                         WHERE id = :id""").params(p).update();
            }
        }
        counts.put("task 처리 반영", updated);
        return lines.size();
    }

    private static void apply(LogLine l) {
        TaskState s = l.task();
        CsvRow r = l.row();
        if (s.always && l.action() != CompletionAction.MEMO) {
            throw r.error("상시 업무는 메모만 남길 수 있습니다");
        }
        switch (l.action()) {
            case COMPLETE -> {
                if (s.done) {
                    throw r.error("이미 완료된 할 일을 다시 완료했습니다");
                }
                s.done = true;
                s.completedBy = l.actorId();
                s.completedAt = l.at();
            }
            case CANCEL -> {
                if (!s.done) {
                    throw r.error("완료되지 않은 할 일을 취소했습니다");
                }
                // 완료 취소 → 확인도 함께 무효
                s.done = false;
                s.completedBy = null;
                s.completedAt = null;
                s.reviewedBy = null;
                s.reviewedAt = null;
            }
            case REVIEW -> {
                if (!s.requiresLeaderCheck) {
                    throw r.error("리더 확인 대상이 아닌 할 일을 확인했습니다");
                }
                if (!s.done || s.reviewedBy != null) {
                    throw r.error("완료되지 않았거나 이미 확인된 할 일을 확인했습니다");
                }
                s.reviewedBy = l.actorId();
                s.reviewedAt = l.at();
            }
            case REVIEW_CANCEL -> {
                if (s.reviewedBy == null) {
                    throw r.error("확인되지 않은 할 일의 확인을 취소했습니다");
                }
                s.reviewedBy = null;
                s.reviewedAt = null;
            }
            case MEMO -> {
                // 메모는 상태를 바꾸지 않는다
            }
            case ATTENTION_RESOLVE -> {
                // 확인 필요 표시만 끈다. 예시 데이터에는 확인 필요가 없어 바꿀 캐시가 없음
            }
        }
        s.touched = true;
    }

    private Map<TaskRef, TaskState> loadTasks() {
        Map<TaskRef, TaskState> tasks = new HashMap<>();
        jdbc.sql("""
                SELECT t.id, c.external_key, tt.template_key, t.cycle_no, t.requires_leader_check,
                       tt.base_date_type = 'ALWAYS' AS always
                  FROM task t
                  JOIN course c ON c.id = t.course_id
                  JOIN task_template tt ON tt.id = t.template_id
                 WHERE t.status <> 'OBSOLETE'""")
                .query(rs -> {
                    TaskState s = new TaskState(rs.getLong("id"), rs.getBoolean("requires_leader_check"), rs.getBoolean("always"));
                    tasks.put(new TaskRef(rs.getString("external_key"), rs.getString("template_key"), rs.getInt("cycle_no")), s);
                });
        return tasks;
    }

    /** 사람마다 가장 높은 역할. Role 선언 순서가 ASSIGNEE < LEADER < ADMIN */
    private Map<Long, Role> highestRoles() {
        Map<Long, Role> roles = new HashMap<>();
        jdbc.sql("SELECT user_id, role FROM user_role")
                .query(rs -> {
                    Role role = Role.valueOf(rs.getString("role"));
                    roles.merge(rs.getLong("user_id"), role, (a, b) -> a.compareTo(b) >= 0 ? a : b);
                });
        return roles;
    }

    private static OffsetDateTime parseTime(CsvRow r) {
        String at = r.required("at");
        try {
            return OffsetDateTime.parse(at);
        } catch (DateTimeParseException e) {
            throw r.error("at 값의 형식이 맞지 않습니다 (" + at + "). 예: 2026-10-26T09:30:00+09:00");
        }
    }

    // ------------------------------------------------------------------ 공통

    private CsvTable csv(String relative) {
        Path file = seedRoot.resolve(relative);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("시드 파일이 없습니다: " + file);
        }
        return CsvReader.read(file);
    }

    private static Long ref(Map<String, Long> map, String key, CsvRow r, String column) {
        Long id = map.get(key);
        if (id == null) {
            throw r.error(column + " 값에 해당하는 항목이 없습니다 (" + key + ")");
        }
        return id;
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase();
    }

    /** 1차에서 넣은 이름 → ID (같은 트랜잭션이라 바로 보인다) */
    private final class Lookup {
        final Map<String, Long> business = names("SELECT name AS k, id FROM business");
        final Map<String, Long> orgUnit = names("SELECT name AS k, id FROM org_unit");
        final Map<String, Long> areaByCode = names("SELECT code AS k, id FROM area ORDER BY sort_order, id");
        final Map<String, Long> user = names("SELECT email AS k, id FROM app_user");

        private Map<String, Long> names(String sql) {
            Map<String, Long> map = new LinkedHashMap<>();
            jdbc.sql(sql).query(rs -> {
                map.put(rs.getString("k"), rs.getLong("id"));
            });
            return map;
        }
    }

    private record TaskRef(String externalKey, String templateKey, int cycleNo) {
        /** 오류 메시지용 표기 */
        String label() {
            return "(" + externalKey + ", " + templateKey + ", 주기 " + cycleNo + ")";
        }
    }

    private record LogLine(CsvRow row, TaskState task, CompletionAction action, Long actorId, Role role,
                           Long onBehalfOfId, OffsetDateTime at, String memo) {
    }

    /** 재생 중인 할 일 상태 (끝나면 task 에 한 번에 반영) */
    private static final class TaskState {
        final long id;
        final boolean requiresLeaderCheck;
        final boolean always;
        boolean touched;
        boolean done;
        Long completedBy;
        OffsetDateTime completedAt;
        Long reviewedBy;
        OffsetDateTime reviewedAt;

        TaskState(long id, boolean requiresLeaderCheck, boolean always) {
            this.id = id;
            this.requiresLeaderCheck = requiresLeaderCheck;
            this.always = always;
        }
    }
}
