package com.rocket.portal.seed;

import com.rocket.portal.schedule.LengthTypeCalculator;
import com.rocket.portal.task.service.TaskGenerationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 대용량 예시 데이터 (성능 시험용, PROJECT_OVERVIEW 평가 항목 「대용량 예시 데이터」).
 * 과정 300개 · 할 일 약 2만 건을 한 명령으로 만든다: {@code ./gradlew seedLarge} (= --seed-large).
 * <p>
 * 규칙
 * - 기본 예시 데이터(./gradlew seed)가 먼저 들어가 있어야 한다. 사업·템플릿·조직 단위·영역·사용자를 그대로 쓴다
 * - 업무 내용은 코드에 넣지 않는다. 과정 이름은 「대용량 과정 0001」 같은 중립 이름, 할 일은 시드 템플릿에서 만든다
 * - 지우기는 기본 예시 데이터와 같이 {@code ./gradlew seedReset} 한 번 (업무 테이블 전체 비움)
 * - 할 일은 과정 등록과 같은 계산(TaskGenerationService)으로 만든다 → 마감·월 주기·당긴 사유가 실제와 같다
 * - 과정마다 따로 커밋한다 (2만 건을 한 트랜잭션에 올리면 느리고 메모리를 많이 씀). 중간에 실패하면 seedReset 후 다시
 * <p>
 * 모양 (목록·홈 API 가 실제처럼 섞인 상태를 보게)
 * - 시작일은 오늘 기준 약 18개월 전 ~ 4개월 뒤에 고르게, 기간은 9~36개월 (월 주기 할 일이 많아져 과정당 평균 약 68건, 시드 템플릿 기준)
 * - 사업·조직 단위는 돌아가며, 영역마다 그 영역 담당자 중 한 명(4개 중 하나는 공동 담당 두 명)
 * - 마감이 지난 할 일의 80%는 완료(처리 기록 COMPLETE), 그중 리더 확인 대상의 절반은 확인(REVIEW)
 *   → 나머지는 기한 지남·확인 대기로 남는다
 */
@Slf4j
@Service
public class LargeDataSeeder {

    /** 대용량 과정의 외부 키 앞부분. 기본 예시 데이터(C-0001~)와 겹치지 않게 */
    public static final String KEY_PREFIX = "L-";
    public static final int DEFAULT_COURSES = 300;

    private static final int START_FROM_DAYS = -540;
    private static final int START_TO_DAYS = 120;
    private static final int MIN_MONTHS = 9;
    private static final int MONTH_SPREAD = 28;   // 9 ~ 36개월

    private final JdbcClient jdbc;
    private final TaskGenerationService taskGeneration;
    private final TransactionTemplate tx;
    private final Clock clock;

    public LargeDataSeeder(JdbcClient jdbc, TaskGenerationService taskGeneration,
                           PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbc = jdbc;
        this.taskGeneration = taskGeneration;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public Map<String, Integer> seed(int courseCount) {
        if (courseCount < 1) {
            throw new IllegalArgumentException("과정 수는 1 이상이어야 합니다: " + courseCount);
        }
        Base base = loadBase();
        LocalDate today = LocalDate.now(clock);
        log.info("대용량 시드 시작: 과정 {}개 (기준일 {})", courseCount, today);

        int managers = 0;
        int tasks = 0;
        for (int i = 0; i < courseCount; i++) {
            final int n = i;
            Made made = Objects.requireNonNull(tx.execute(status -> createCourse(n, courseCount, base, today)));
            managers += made.managers();
            tasks += made.tasks();
            if ((i + 1) % 50 == 0) {
                log.info("  과정 {}/{} (할 일 {}건)", i + 1, courseCount, tasks);
            }
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("course", courseCount);
        counts.put("course_area_manager", managers);
        counts.put("task", tasks);
        tx.executeWithoutResult(status -> completePastTasks(base, today, counts));
        log.info("대용량 시드 완료: {}", counts);
        return counts;
    }

    // ------------------------------------------------------------------ 과정

    private Made createCourse(int i, int total, Base base, LocalDate today) {
        long businessId = base.businessIds.get(i % base.businessIds.size());
        Long orgUnitId = base.orgUnitIds.get(i % base.orgUnitIds.size());
        // 시작일을 기간 안에 고르게 펼친다. 기간은 11 씩 건너뛰며 돌려 시작일과 따로 놀게
        int startOffset = START_FROM_DAYS + (int) ((long) (START_TO_DAYS - START_FROM_DAYS) * i / Math.max(1, total - 1));
        int months = MIN_MONTHS + (i * 11) % MONTH_SPREAD;
        LocalDate start = today.plusDays(startOffset);
        LocalDate end = start.plusMonths(months).minusDays(1);

        Map<String, Object> p = new HashMap<>();
        p.put("businessId", businessId);
        p.put("key", KEY_PREFIX + "%04d".formatted(i + 1));
        p.put("name", "대용량 과정 %04d".formatted(i + 1));
        p.put("start", start);
        p.put("end", end);
        p.put("capacity", 20 + i % 11);
        p.put("lengthType", LengthTypeCalculator.of(start, end).name());
        p.put("orgUnitId", orgUnitId);
        Long courseId = jdbc.sql("""
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id)
                VALUES (:businessId, :key, :name, :start, :end, :capacity, :lengthType, :orgUnitId) RETURNING id""")
                .params(p).query(Long.class).single();

        int managers = 0;
        for (Map.Entry<Long, List<Person>> area : base.assigneesByArea.entrySet()) {
            List<Person> people = area.getValue();
            List<Person> picked = new ArrayList<>();
            picked.add(people.get(i % people.size()));
            if (i % 4 == 0 && people.size() > 1) {
                picked.add(people.get((i + 1) % people.size()));   // 공동 담당
            }
            for (Person person : picked) {
                jdbc.sql("""
                        INSERT INTO course_area_manager (course_id, area_id, email, user_id)
                        VALUES (:courseId, :areaId, :email, :userId)""")
                        .param("courseId", courseId).param("areaId", area.getKey())
                        .param("email", person.email()).param("userId", person.id())
                        .update();
                managers++;
            }
        }
        return new Made(managers, taskGeneration.generateForNewCourse(courseId));
    }

    // ------------------------------------------------------------------ 처리 기록

    /**
     * 마감이 지난 할 일 80%를 완료하고, 그중 리더 확인 대상 절반을 확인한다.
     * 처리 기록(completion_log)을 먼저 넣고 task 캐시를 기록에 맞춘다 (CourseSeeder 와 같은 원칙: 기록이 원본).
     * 완료한 사람은 그 영역(영역 없는 할 일은 과정)의 첫 담당자, 없으면 관리자. 시각은 마감일 0~2일 전 10:00 KST.
     */
    private void completePastTasks(Base base, LocalDate today, Map<String, Integer> counts) {
        int completed = jdbc.sql("""
                INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at)
                SELECT d.id, 'COMPLETE', d.actor,
                       COALESCE((SELECT CASE WHEN bool_or(r.role = 'ADMIN') THEN 'ADMIN'
                                             WHEN bool_or(r.role = 'LEADER') THEN 'LEADER'
                                             ELSE 'ASSIGNEE' END
                                   FROM user_role r WHERE r.user_id = d.actor), 'ASSIGNEE'),
                       ((d.due_date - (d.id % 3)::int) + time '10:00') AT TIME ZONE 'Asia/Seoul'
                  FROM (SELECT t.id, t.due_date,
                               COALESCE((SELECT m.user_id FROM course_area_manager m
                                          WHERE m.course_id = t.course_id AND m.user_id IS NOT NULL
                                            AND (t.area_id IS NULL OR m.area_id = t.area_id)
                                          ORDER BY m.id LIMIT 1), :adminId) AS actor
                          FROM task t
                          JOIN course c ON c.id = t.course_id
                         WHERE c.external_key LIKE :prefix
                           AND t.status = 'TODO' AND t.due_date < :today
                           AND t.id % 10 < 8) d""")
                .param("adminId", base.adminId).param("prefix", KEY_PREFIX + "%").param("today", today)
                .update();
        jdbc.sql("""
                UPDATE task t
                   SET status = 'DONE', completed_by = l.actor_id, completed_at = l.acted_at,
                       alert_reset_at = l.acted_at, updated_at = now()
                  FROM completion_log l, course c
                 WHERE l.task_id = t.id AND l.action = 'COMPLETE'
                   AND c.id = t.course_id AND c.external_key LIKE :prefix AND t.status = 'TODO'""")
                .param("prefix", KEY_PREFIX + "%")
                .update();

        int reviewed = jdbc.sql("""
                INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at)
                SELECT t.id, 'REVIEW', :adminId, 'ADMIN', t.completed_at + interval '1 day'
                  FROM task t
                  JOIN course c ON c.id = t.course_id
                 WHERE c.external_key LIKE :prefix
                   AND t.status = 'DONE' AND t.requires_leader_check AND t.reviewed_by IS NULL
                   AND t.id % 2 = 0""")
                .param("adminId", base.adminId).param("prefix", KEY_PREFIX + "%")
                .update();
        jdbc.sql("""
                UPDATE task t
                   SET reviewed_by = l.actor_id, reviewed_at = l.acted_at, updated_at = now()
                  FROM completion_log l, course c
                 WHERE l.task_id = t.id AND l.action = 'REVIEW'
                   AND c.id = t.course_id AND c.external_key LIKE :prefix AND t.reviewed_by IS NULL""")
                .param("prefix", KEY_PREFIX + "%")
                .update();
        counts.put("completion_log COMPLETE", completed);
        counts.put("completion_log REVIEW", reviewed);
    }

    // ------------------------------------------------------------------ 기본 데이터

    /** 기본 예시 데이터에서 쓸 것을 읽는다. 없거나 대용량이 이미 있으면 바로 멈춘다 (반쯤 들어간 상태를 만들지 않게) */
    private Base loadBase() {
        int existing = jdbc.sql("SELECT count(*) FROM course WHERE external_key LIKE :prefix")
                .param("prefix", KEY_PREFIX + "%").query(Integer.class).single();
        if (existing > 0) {
            throw new IllegalStateException("대용량 예시 데이터가 이미 있습니다(과정 " + existing
                    + "개). 다시 넣으려면 ./gradlew reseedLarge 를 실행하세요.");
        }
        List<Long> businessIds = jdbc.sql("""
                        SELECT b.id FROM business b
                         WHERE b.is_active
                           AND EXISTS (SELECT 1 FROM task_template tt WHERE tt.business_id = b.id AND tt.is_active)
                         ORDER BY b.sort_order, b.id""")
                .query(Long.class).list();
        List<Long> orgUnitIds = jdbc.sql("SELECT id FROM org_unit WHERE is_active ORDER BY sort_order, id")
                .query(Long.class).list();
        List<Long> admins = jdbc.sql("""
                        SELECT u.id FROM app_user u
                         WHERE u.status = 'ACTIVE' AND EXISTS (SELECT 1 FROM user_role r WHERE r.user_id = u.id AND r.role = 'ADMIN')
                         ORDER BY u.id""")
                .query(Long.class).list();
        Map<Long, List<Person>> assigneesByArea = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT ua.area_id, u.id, u.email
                          FROM user_area ua
                          JOIN app_user u ON u.id = ua.user_id
                          JOIN area a ON a.id = ua.area_id
                         WHERE u.status = 'ACTIVE' AND a.is_active
                           AND EXISTS (SELECT 1 FROM user_role r WHERE r.user_id = u.id AND r.role = 'ASSIGNEE')
                         ORDER BY a.sort_order, a.id, u.id""")
                .query(rs -> {
                    assigneesByArea.computeIfAbsent(rs.getLong("area_id"), k -> new ArrayList<>())
                            .add(new Person(rs.getLong("id"), rs.getString("email")));
                });
        if (businessIds.isEmpty() || orgUnitIds.isEmpty() || admins.isEmpty() || assigneesByArea.isEmpty()) {
            throw new IllegalStateException("기본 예시 데이터(사업·템플릿·조직 단위·관리자·영역 담당자)가 없습니다. "
                    + "먼저 ./gradlew seed 를 실행하세요.");
        }
        return new Base(businessIds, orgUnitIds, admins.getFirst(), assigneesByArea);
    }

    /** 과정 하나에서 만든 배정 줄 수·할 일 수 */
    private record Made(int managers, int tasks) {
    }

    private record Person(long id, String email) {
    }

    private record Base(List<Long> businessIds, List<Long> orgUnitIds, long adminId,
                        Map<Long, List<Person>> assigneesByArea) {
    }
}
