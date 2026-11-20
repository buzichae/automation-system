package com.rocket.portal.course;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.rocket.portal.task.service.TaskGenerationService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 과정 관리 API (05-admin-courses.md, 질의응답 13·19·20·22·26·28·29번, 공통 테스트 C01).
 * 오늘은 2026-11-09(월) KST, 공휴일은 2026-12-25 하나.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + CourseApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CourseApiTest.ClockOverride.class})
class CourseApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");

    // setUp 의 INSERT 순서대로 ID 가 1부터
    private static final long COURSE_1 = 1, C01_COURSE = 2;
    private static final long T1_START = 1, T3_MONTHLY = 3, C1_DONE = 4, C2_TODO = 5;
    private static final String ADMIN = "admin01@example.com", ORG_LEADER = "lead01@example.com",
            AREA_LEADER = "alead01@example.com", ASSIGNEE = "user01@example.com";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private TaskGenerationService taskGeneration;
    @Autowired
    private MutableClock clock;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockOverride {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(TODAY, ClockConfig.KST);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(TODAY);
        reset.reset();
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1), ('조직 단위 2', 2);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1), ('area2', '영역 2', 2);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('alead01@example.com', '영역 리더 1', 'ACTIVE', 1),
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('user02@example.com', '담당자 2', 'ACTIVE', 2),
                    ('gone01@example.com', '퇴사자 1', 'INACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1),
                    (3, 'LEADER', 'AREA', 2),
                    (4, 'ASSIGNEE', NULL, NULL),
                    (5, 'ASSIGNEE', NULL, NULL),
                    (6, 'ASSIGNEE', NULL, NULL);
                INSERT INTO holiday (holiday_date, name) VALUES ('2026-12-25', '공휴일 1');
                INSERT INTO business (name) VALUES ('사업 1'), ('사업 2');
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, base_date_type, sort_order) VALUES
                    (1, 'T1', '할 일 T1', '준비', 1, 'START_DATE', 1),
                    (1, 'T2', '할 일 T2', '운영', 2, 'END_DATE', 2),
                    (1, 'T3', '할 일 T3', '운영', 1, 'MONTHLY_CYCLE_END', 3),
                    (2, 'C1', '할 일 C1', '종료', 1, 'END_DATE', 1),
                    (2, 'C2', '할 일 C2', '종료', 2, 'END_DATE', 2);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days) VALUES
                    (1, 'DEFAULT', '', 7), (2, 'DEFAULT', '', 1), (3, 'DEFAULT', '', 0),
                    (4, 'DEFAULT', '', 1), (5, 'DEFAULT', '', 1);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id, deleted_at)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 20, 'SHORT', 1, NULL),
                           (2, 'C01', '과정 C01', '2026-11-02', '2026-12-24', 20, 'SHORT', 2, NULL),
                           (1, 'C-OLD', '보관된 과정', '2026-01-05', '2026-03-31', 20, 'SHORT', 1, now());
                INSERT INTO course_area_manager (course_id, area_id, email, user_id) VALUES
                    (1, 1, 'user01@example.com', 4),
                    (1, 2, 'gone01@example.com', 6),
                    (2, 1, 'user02@example.com', 5),
                    (2, 2, 'user02@example.com', 5);
                """).update();
        taskGeneration.generateForNewCourse(COURSE_1);
        taskGeneration.generateForNewCourse(C01_COURSE);
        // C01: 종료일+1 할 일 2건 중 1건 완료
        jdbc.sql("UPDATE task SET status = 'DONE', completed_by = 5, completed_at = now() WHERE template_id = :t")
                .param("t", C1_DONE).update();
    }

    // ------------------------------------------------------------------ 도우미

    private static RequestPostProcessor xsrf() {
        return request -> {
            String token = UUID.randomUUID().toString();
            List<Cookie> cookies = new ArrayList<>(request.getCookies() == null ? List.of() : Arrays.asList(request.getCookies()));
            cookies.add(new Cookie("XSRF-TOKEN", token));
            request.setCookies(cookies.toArray(Cookie[]::new));
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }

    private Cookie loginAs(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("SESSION");
    }

    private ResultActions postJson(String as, String path, String body) throws Exception {
        return mvc.perform(post(path).cookie(loginAs(as)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions patchCourse(String as, long id, String body) throws Exception {
        return mvc.perform(patch("/api/admin/courses/{id}", id).cookie(loginAs(as)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions list(String as, String... params) throws Exception {
        var request = get("/api/admin/courses").cookie(loginAs(as));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    /** (OBSOLETE 아닌) 할 일 한 건 */
    private Map<String, Object> task(long courseId, long templateId, int cycleNo) {
        return jdbc.sql("""
                        SELECT id, status, due_date, needs_attention, cycle_start_date FROM task
                         WHERE course_id = :c AND template_id = :t AND cycle_no = :n AND status <> 'OBSOLETE'""")
                .param("c", courseId).param("t", templateId).param("n", cycleNo).query().singleRow();
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    private static Date date(String iso) {
        return Date.valueOf(LocalDate.parse(iso));
    }

    private static final String NEW_COURSE = """
            {"externalKey":"C-NEW","business":"사업 1","name":"새 과정","startDate":"2026-12-01",
             "endDate":"2027-05-31","capacity":30,"orgUnit":"조직 단위 1",
             "assignees":{"영역 1":["USER01@example.com","nobody@example.com"]}}""";

    // ------------------------------------------------------------------ 등록

    @Nested
    @DisplayName("과정 등록 POST /api/admin/courses (20·29번)")
    class Create {

        @Test
        @DisplayName("201: 길이 구분 계산, 할 일 자동 생성(월 주기는 주기마다), 없는 이메일·미배정 영역은 경고")
        void create() throws Exception {
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.course.id").value(4))
                    .andExpect(jsonPath("$.course.externalKey").value("C-NEW"))
                    .andExpect(jsonPath("$.course.business").value("사업 1"))
                    .andExpect(jsonPath("$.course.orgUnit").value("조직 단위 1"))
                    .andExpect(jsonPath("$.course.lengthType").value("LONG"))     // 12-01 ~ 05-31 = 182일
                    .andExpect(jsonPath("$.course.status").value("UPCOMING"))
                    .andExpect(jsonPath("$.course.progress").value(0))
                    .andExpect(jsonPath("$.course.assignees['영역 1'][0].email").value("user01@example.com"))
                    .andExpect(jsonPath("$.course.assignees['영역 1'][0].name").value("담당자 1"))
                    .andExpect(jsonPath("$.course.assignees['영역 1'][0].exists").value(true))
                    .andExpect(jsonPath("$.course.assignees['영역 1'][1].email").value("nobody@example.com"))
                    .andExpect(jsonPath("$.course.assignees['영역 1'][1].name").value(nullValue()))
                    .andExpect(jsonPath("$.course.assignees['영역 1'][1].exists").value(false))
                    .andExpect(jsonPath("$.course.assignees['영역 2']", empty()))
                    .andExpect(jsonPath("$.course.warnings",
                            contains("UNASSIGNED_AREA:영역 2", "UNKNOWN_USER:nobody@example.com")))
                    // 시작일 1 + 종료일 1 + 월 주기 6 (12월~5월)
                    .andExpect(jsonPath("$.createdTasks").value(8));

            assertThat(count("SELECT count(*) FROM task WHERE course_id = 4")).isEqualTo(8);
            assertThat(count("SELECT count(*) FROM course_area_manager WHERE course_id = 4 AND user_id = 4")).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM course_area_manager WHERE course_id = 4 AND user_id IS NULL")).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'COURSE_CREATE' AND target_id = 4")).isEqualTo(1);
        }

        @Test
        @DisplayName("외부 키 중복 → 409 EXTERNAL_KEY_DUPLICATE, 보관된 과정의 키 → 409 EXTERNAL_KEY_ARCHIVED")
        void duplicateKey() throws Exception {
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE.replace("C-NEW", "C-1"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("EXTERNAL_KEY_DUPLICATE"));
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE.replace("C-NEW", "C-OLD"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("EXTERNAL_KEY_ARCHIVED"));
        }

        @Test
        @DisplayName("종료일이 시작일보다 빠름·필수 값 없음·없는 영역·이메일 형식 → 400, 저장 안 됨")
        void validation() throws Exception {
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE.replace("2027-05-31", "2026-11-30"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message").value("종료일이 시작일보다 빠릅니다."));
            for (String body : List.of(
                    NEW_COURSE.replace("\"name\":\"새 과정\",", ""),
                    NEW_COURSE.replace("\"capacity\":30", "\"capacity\":-1"),
                    NEW_COURSE.replace("영역 1", "없는 영역"),
                    NEW_COURSE.replace("조직 단위 1", "없는 조직"),
                    NEW_COURSE.replace("nobody@example.com", "not-an-email"),
                    NEW_COURSE.replace("\"nobody@example.com\"", "null"))) {
                postJson(ADMIN, "/api/admin/courses", body)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            }
            assertThat(count("SELECT count(*) FROM course")).isEqualTo(3);
        }

        @Test
        @DisplayName("명세서에 없는 필드를 같이 보내도 무시하고 등록 (lengthType 을 보내도 서버가 계산)")
        void unknownFieldsIgnored() throws Exception {
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE.replace("{\"externalKey\"",
                    "{\"lengthType\":\"SHORT\",\"somethingNew\":1,\"externalKey\""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.course.lengthType").value("LONG"));
        }

        @Test
        @DisplayName("리더는 등록 불가 (403)")
        void leaderDenied() throws Exception {
            postJson(ORG_LEADER, "/api/admin/courses", NEW_COURSE).andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 목록

    @Nested
    @DisplayName("과정 관리 목록 GET /api/admin/courses")
    class ListCourses {

        @Test
        @DisplayName("기본: 보관 안 된 과정, 시작일 내림차순(같으면 ID 내림차순), 상태·담당자·경고")
        void defaults() throws Exception {
            list(ADMIN)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.page").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(C01_COURSE))
                    .andExpect(jsonPath("$.items[1].id").value(COURSE_1))
                    .andExpect(jsonPath("$.items[1].status").value("ONGOING"))
                    .andExpect(jsonPath("$.items[1].assignees['영역 2'][0].email").value("gone01@example.com"))
                    .andExpect(jsonPath("$.items[1].warnings", contains("INACTIVE_USER:gone01@example.com")))
                    .andExpect(jsonPath("$.items[0].warnings", empty()));
        }

        @Test
        @DisplayName("거르기: 사업·상태·검색·경고·보관")
        void filters() throws Exception {
            list(ADMIN, "business", "사업 2").andExpect(jsonPath("$.items[*].id", contains(2)));
            list(ADMIN, "status", "UPCOMING").andExpect(jsonPath("$.total").value(0));
            list(ADMIN, "status", "ONGOING").andExpect(jsonPath("$.total").value(2));
            list(ADMIN, "q", "c01").andExpect(jsonPath("$.items[*].id", contains(2)));
            list(ADMIN, "warning", "true").andExpect(jsonPath("$.items[*].id", contains(1)));
            list(ADMIN, "archived", "true").andExpect(jsonPath("$.items[*].externalKey", contains("C-OLD")))
                    .andExpect(jsonPath("$.items[0].status").value("ENDED"));
            list(ADMIN, "sort", "name,asc").andExpect(jsonPath("$.items[*].id", contains(1, 2)));
        }

        @Test
        @DisplayName("진행률: 마감이 지난 할 일 중 완료 비율 (상시 업무 제외)")
        void progress() throws Exception {
            clock.set(Instant.parse("2026-11-20T00:00:00Z"));
            // 11-20 기준 과정 1에서 마감이 지난 할 일 = T1(11-09) 하나
            list(ADMIN, "q", "C-1").andExpect(jsonPath("$.items[0].progress").value(0));
            jdbc.sql("UPDATE task SET status = 'DONE' WHERE course_id = 1 AND template_id = :t")
                    .param("t", T1_START).update();
            list(ADMIN, "q", "C-1").andExpect(jsonPath("$.items[0].progress").value(100));
        }

        @Test
        @DisplayName("잘못된 정렬 400, 리더 403")
        void errors() throws Exception {
            list(ADMIN, "sort", "password,asc").andExpect(status().isBadRequest());
            list(ORG_LEADER).andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 배정 변경

    @Nested
    @DisplayName("담당 배정 변경 PATCH /api/admin/courses/{id} assignees (13·19번)")
    class Assign {

        @Test
        @DisplayName("관리자: 보낸 영역만 교체, 할 일은 그대로(새 담당자에게 넘어감), 감사 로그")
        void replace() throws Exception {
            int tasksBefore = count("SELECT count(*) FROM task WHERE course_id = 1");
            patchCourse(ADMIN, COURSE_1, "{\"assignees\":{\"영역 2\":[\"user02@example.com\"]}}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.course.assignees['영역 1'][0].email").value("user01@example.com"))
                    .andExpect(jsonPath("$.course.assignees['영역 2'][*].email", contains("user02@example.com")))
                    .andExpect(jsonPath("$.course.warnings", empty()))
                    .andExpect(jsonPath("$.recalculatedCount").value(0));

            assertThat(count("SELECT count(*) FROM course_area_manager WHERE course_id = 1 AND email = 'gone01@example.com'"))
                    .isZero();
            assertThat(count("SELECT count(*) FROM task WHERE course_id = 1")).isEqualTo(tasksBefore);
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'COURSE_ASSIGNEES_CHANGE' AND target_id = 1"))
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("빈 배열이면 그 영역 미배정 → UNASSIGNED_AREA 경고")
        void clear() throws Exception {
            patchCourse(ADMIN, COURSE_1, "{\"assignees\":{\"영역 2\":[]}}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.course.assignees['영역 2']", empty()))
                    .andExpect(jsonPath("$.course.warnings", contains("UNASSIGNED_AREA:영역 2")));
        }

        @Test
        @DisplayName("조직 단위 리더: 자기 조직 과정만 (다른 조직 403 OUT_OF_SCOPE)")
        void orgLeader() throws Exception {
            patchCourse(ORG_LEADER, COURSE_1, "{\"assignees\":{\"영역 2\":[\"user01@example.com\"]}}")
                    .andExpect(status().isOk());
            patchCourse(ORG_LEADER, C01_COURSE, "{\"assignees\":{\"영역 2\":[\"user01@example.com\"]}}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));
        }

        @Test
        @DisplayName("영역 리더: 다른 조직 과정이어도 자기 영역만 (다른 영역 403 OUT_OF_SCOPE)")
        void areaLeader() throws Exception {
            patchCourse(AREA_LEADER, C01_COURSE, "{\"assignees\":{\"영역 2\":[\"user01@example.com\"]}}")
                    .andExpect(status().isOk());
            patchCourse(AREA_LEADER, C01_COURSE, "{\"assignees\":{\"영역 1\":[\"user01@example.com\"]}}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));
        }

        @Test
        @DisplayName("리더의 일정 변경·담당자의 배정 변경 → 403 FORBIDDEN")
        void forbidden() throws Exception {
            patchCourse(ORG_LEADER, COURSE_1, "{\"endDate\":\"2026-12-30\"}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            patchCourse(ASSIGNEE, COURSE_1, "{\"assignees\":{\"영역 1\":[\"user01@example.com\"]}}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        }

        @Test
        @DisplayName("없는·보관된 과정 404, 빈 요청 400")
        void errors() throws Exception {
            patchCourse(ADMIN, 999, "{\"assignees\":{}}").andExpect(status().isNotFound());
            patchCourse(ADMIN, 3, "{\"assignees\":{}}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.message").value("과정을 찾을 수 없습니다."));
            patchCourse(ADMIN, COURSE_1, "{}").andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------ 일정 변경

    @Nested
    @DisplayName("일정 변경 PATCH /api/admin/courses/{id} startDate·endDate (26번)")
    class Reschedule {

        @Test
        @DisplayName("C01 종료일 12-24 → 12-30: 미완료 건 마감 12/31, 완료 건은 12/24 그대로, 변경 이력 1건")
        void c01() throws Exception {
            assertThat(task(C01_COURSE, C2_TODO, 0).get("due_date")).isEqualTo(date("2026-12-24"));   // 12-25 공휴일 → 당김

            patchCourse(ADMIN, C01_COURSE, "{\"endDate\":\"2026-12-30\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.course.endDate").value("2026-12-30"))
                    .andExpect(jsonPath("$.recalculatedCount").value(1))
                    .andExpect(jsonPath("$.keptDoneCount").value(1))
                    .andExpect(jsonPath("$.needsAttentionCount").value(0));

            assertThat(task(C01_COURSE, C2_TODO, 0).get("due_date")).isEqualTo(date("2026-12-31"));
            Map<String, Object> done = task(C01_COURSE, C1_DONE, 0);
            assertThat(done.get("status")).isEqualTo("DONE");
            assertThat(done.get("due_date")).isEqualTo(date("2026-12-24"));
            assertThat(done.get("needs_attention")).isEqualTo(false);

            Map<String, Object> history = jdbc.sql("SELECT * FROM course_schedule_history WHERE course_id = :c")
                    .param("c", C01_COURSE).query().singleRow();
            assertThat(history.get("old_end_date")).isEqualTo(date("2026-12-24"));
            assertThat(history.get("new_end_date")).isEqualTo(date("2026-12-30"));
            assertThat(history.get("source")).isEqualTo("MANUAL");
            assertThat(history.get("kept_done_task_count")).isEqualTo(1);
            assertThat(history.get("recalculated_task_count")).isEqualTo(1);
            assertThat(history.get("changed_by")).isEqualTo(1L);
        }

        @Test
        @DisplayName("C02 C01의 완료 건을 완료 취소: 리더 확인도 해제, 취소 기록 남음, 마감은 새 일정 기준 12/31")
        void c02() throws Exception {
            long doneId = ((Number) task(C01_COURSE, C1_DONE, 0).get("id")).longValue();
            // 담당자 완료 + 리더 확인이 있었던 것으로
            jdbc.sql("""
                    UPDATE task SET requires_leader_check = true, reviewed_by = 2, reviewed_at = now() WHERE id = :id;
                    INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at) VALUES
                        (:id, 'COMPLETE', 5, 'ASSIGNEE', '2026-11-05T01:00:00Z'),
                        (:id, 'REVIEW', 2, 'LEADER', '2026-11-06T01:00:00Z');
                    """).param("id", doneId).update();
            patchCourse(ADMIN, C01_COURSE, "{\"endDate\":\"2026-12-30\"}").andExpect(status().isOk());

            postJson(ADMIN, "/api/tasks/" + doneId + "/cancel", "")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.isDone").value(false))
                    .andExpect(jsonPath("$.isConfirmed").value(false))
                    .andExpect(jsonPath("$.dueDate").value("2026-12-31"))
                    .andExpect(jsonPath("$.status").value("PLANNED"))
                    .andExpect(jsonPath("$.logs[*].action", contains("CANCEL", "REVIEW", "COMPLETE")))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ADMIN"));

            Map<String, Object> row = jdbc.sql("SELECT status, reviewed_by, completed_by, due_date FROM task WHERE id = :id")
                    .param("id", doneId).query().singleRow();
            assertThat(row.get("status")).isEqualTo("TODO");
            assertThat(row.get("reviewed_by")).isNull();
            assertThat(row.get("completed_by")).isNull();
            assertThat(row.get("due_date")).isEqualTo(date("2026-12-31"));
        }

        @Test
        @DisplayName("26번: 시작일이 바뀌어 월 주기가 달라지면 완료한 주기는 그대로 두고 확인 필요, 미완료는 새 주기로")
        void monthlyCycleShift() throws Exception {
            jdbc.sql("UPDATE task SET status = 'DONE' WHERE course_id = 1 AND template_id = :t AND cycle_no = 1")
                    .param("t", T3_MONTHLY).update();

            patchCourse(ADMIN, COURSE_1, "{\"startDate\":\"2026-11-05\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.needsAttentionCount").value(1))
                    .andExpect(jsonPath("$.keptDoneCount").value(1));

            Map<String, Object> doneCycle = task(COURSE_1, T3_MONTHLY, 1);
            assertThat(doneCycle.get("needs_attention")).isEqualTo(true);
            assertThat(doneCycle.get("cycle_start_date")).isEqualTo(date("2026-11-02"));   // 원래 기간 그대로
            assertThat(task(COURSE_1, T3_MONTHLY, 2).get("cycle_start_date")).isEqualTo(date("2026-12-05"));
            assertThat(task(COURSE_1, T1_START, 0).get("due_date")).isEqualTo(date("2026-11-12"));
        }

        @Test
        @DisplayName("길이 구분이 바뀌면 다시 계산, 같은 날짜로 보내면 이력 없음")
        void lengthTypeAndNoop() throws Exception {
            patchCourse(ADMIN, COURSE_1, "{\"startDate\":\"2026-11-02\",\"endDate\":\"2026-12-31\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recalculatedCount").value(0));
            assertThat(count("SELECT count(*) FROM course_schedule_history")).isZero();

            patchCourse(ADMIN, COURSE_1, "{\"endDate\":\"2027-05-31\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.course.lengthType").value("LONG"));
        }

        @Test
        @DisplayName("날짜가 2000-01-01 ~ 2100-12-31 밖이면 400 (등록·일정 변경·미리보기), 저장 안 됨")
        void outOfRange() throws Exception {
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE.replace("2027-05-31", "9999-12-31"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.message")
                            .value("날짜는 2000-01-01 ~ 2100-12-31 사이여야 합니다 (종료일: 9999-12-31)."));
            postJson(ADMIN, "/api/admin/courses", NEW_COURSE.replace("2026-12-01", "1999-12-31"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message")
                            .value("날짜는 2000-01-01 ~ 2100-12-31 사이여야 합니다 (시작일: 1999-12-31)."));
            assertThat(count("SELECT count(*) FROM course")).isEqualTo(3);

            patchCourse(ADMIN, COURSE_1, "{\"endDate\":\"2101-01-01\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            postJson(ADMIN, "/api/admin/courses/" + COURSE_1 + "/reschedule-preview",
                    "{\"startDate\":\"2026-11-02\",\"endDate\":\"9999-12-31\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            // 경계값은 받음
            patchCourse(ADMIN, COURSE_1, "{\"endDate\":\"2100-12-31\"}").andExpect(status().isOk());
        }

        @Test
        @DisplayName("종료일이 시작일보다 빠르면 400")
        void invalidPeriod() throws Exception {
            patchCourse(ADMIN, COURSE_1, "{\"endDate\":\"2026-10-01\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message").value("종료일이 시작일보다 빠릅니다."));
        }
    }

    // ------------------------------------------------------------------ 미리보기

    @Nested
    @DisplayName("일정 변경 미리보기 POST /api/admin/courses/{id}/reschedule-preview")
    class Preview {

        @Test
        @DisplayName("C01 과 같은 변경을 저장 없이 계산: 미완료 1건 12/24 → 12/31, 완료 1건 유지")
        void preview() throws Exception {
            postJson(ADMIN, "/api/admin/courses/" + C01_COURSE + "/reschedule-preview",
                    "{\"startDate\":\"2026-11-02\",\"endDate\":\"2026-12-30\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recalculatedCount").value(1))
                    .andExpect(jsonPath("$.recalculated[0].name").value("할 일 C2"))
                    .andExpect(jsonPath("$.recalculated[0].beforeDueDate").value("2026-12-24"))
                    .andExpect(jsonPath("$.recalculated[0].afterDueDate").value("2026-12-31"))
                    .andExpect(jsonPath("$.recalculated[0].change").value("UPDATE"))
                    .andExpect(jsonPath("$.keptDoneCount").value(1))
                    .andExpect(jsonPath("$.needsAttentionCount").value(0));

            assertThat(task(C01_COURSE, C2_TODO, 0).get("due_date")).isEqualTo(date("2026-12-24"));
            assertThat(count("SELECT count(*) FROM course_schedule_history")).isZero();
        }

        @Test
        @DisplayName("주기 수가 줄면 필요 없어질 할 일, 완료 주기가 어긋나면 확인 필요 건수")
        void cycles() throws Exception {
            jdbc.sql("UPDATE task SET status = 'DONE' WHERE course_id = 1 AND template_id = :t AND cycle_no = 1")
                    .param("t", T3_MONTHLY).update();
            // 11-05 ~ 12-03: 주기 1개 (11-05 ~ 12-03) → 주기 2 는 필요 없어짐
            postJson(ADMIN, "/api/admin/courses/" + COURSE_1 + "/reschedule-preview",
                    "{\"startDate\":\"2026-11-05\",\"endDate\":\"2026-12-03\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recalculated[*].change", containsInAnyOrder("UPDATE", "UPDATE", "OBSOLETE")))
                    .andExpect(jsonPath("$.needsAttentionCount").value(1));
        }

        @Test
        @DisplayName("없는 과정 404, 리더 403, 종료일이 빠르면 400")
        void errors() throws Exception {
            postJson(ADMIN, "/api/admin/courses/999/reschedule-preview",
                    "{\"startDate\":\"2026-11-02\",\"endDate\":\"2026-12-30\"}").andExpect(status().isNotFound());
            postJson(ORG_LEADER, "/api/admin/courses/1/reschedule-preview",
                    "{\"startDate\":\"2026-11-02\",\"endDate\":\"2026-12-30\"}").andExpect(status().isForbidden());
            postJson(ADMIN, "/api/admin/courses/1/reschedule-preview",
                    "{\"startDate\":\"2026-11-02\",\"endDate\":\"2026-10-30\"}").andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------ 삭제·복원

    @Nested
    @DisplayName("과정 삭제·복원 DELETE /api/admin/courses/{id}, POST /{id}/restore (22·28번)")
    class DeleteRestore {

        private static final long ARCHIVED_COURSE = 3;

        private ResultActions deleteCourse(String as, long id) throws Exception {
            return mvc.perform(delete("/api/admin/courses/{id}", id).cookie(loginAs(as)).with(xsrf()));
        }

        private ResultActions restore(String as, long id) throws Exception {
            return mvc.perform(post("/api/admin/courses/{id}/restore", id).cookie(loginAs(as)).with(xsrf()));
        }

        /** C01 과정의 할 일 한 건에 처리 기록(메모 포함 어떤 동작이든)을 남긴다 */
        private long addLog(String action) {
            long taskId = jdbc.sql("SELECT id FROM task WHERE course_id = :c AND template_id = :t")
                    .param("c", C01_COURSE).param("t", C1_DONE).query(Long.class).single();
            jdbc.sql("""
                            INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at)
                            VALUES (:t, :a, 5, 'ASSIGNEE', now())""")
                    .param("t", taskId).param("a", action).update();
            return taskId;
        }

        @Test
        @DisplayName("처리 기록 없음 → DELETED: 과정·할 일·담당 배정이 실제로 지워지고 감사 로그 1건")
        void deleteWithoutLogs() throws Exception {
            assertThat(count("SELECT count(*) FROM task WHERE course_id = 1")).isPositive();

            deleteCourse(ADMIN, COURSE_1)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(COURSE_1))
                    .andExpect(jsonPath("$.result").value("DELETED"));

            assertThat(count("SELECT count(*) FROM course WHERE id = 1")).isZero();
            assertThat(count("SELECT count(*) FROM task WHERE course_id = 1")).isZero();
            assertThat(count("SELECT count(*) FROM course_area_manager WHERE course_id = 1")).isZero();
            assertThat(count("""
                    SELECT count(*) FROM audit_log WHERE action = 'COURSE_DELETE' AND target_id = 1
                       AND changes ->> 'result' = 'DELETED' AND changes ->> 'externalKey' = 'C-1'""")).isEqualTo(1);
            // 지운 과정은 복원할 수 없다
            restore(ADMIN, COURSE_1).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("처리 기록 있음 → ARCHIVED: 할 일·처리 기록은 그대로, 목록·상세·할 일에서 사라지고 보관 목록에 나옴")
        void deleteWithLogs() throws Exception {
            long taskId = addLog("MEMO");
            int tasksBefore = count("SELECT count(*) FROM task WHERE course_id = 2");

            deleteCourse(ADMIN, C01_COURSE)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(C01_COURSE))
                    .andExpect(jsonPath("$.result").value("ARCHIVED"));

            assertThat(count("SELECT count(*) FROM course WHERE id = 2 AND deleted_at IS NOT NULL AND deleted_by = 1"))
                    .isEqualTo(1);
            assertThat(count("SELECT count(*) FROM task WHERE course_id = 2")).isEqualTo(tasksBefore);
            assertThat(count("SELECT count(*) FROM completion_log")).isEqualTo(1);
            assertThat(count("""
                    SELECT count(*) FROM audit_log WHERE action = 'COURSE_DELETE' AND target_id = 2
                       AND changes ->> 'result' = 'ARCHIVED'""")).isEqualTo(1);

            list(ADMIN).andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(COURSE_1));
            list(ADMIN, "archived", "true").andExpect(jsonPath("$.items[*].id",
                    containsInAnyOrder((int) C01_COURSE, (int) ARCHIVED_COURSE)));
            mvc.perform(get("/api/courses/{id}", C01_COURSE).cookie(loginAs(ADMIN))).andExpect(status().isNotFound());
            mvc.perform(get("/api/tasks/{id}", taskId).cookie(loginAs(ADMIN))).andExpect(status().isNotFound());

            // 보관된 과정을 다시 삭제하면 404 (복원만 가능), 변경도 404
            deleteCourse(ADMIN, C01_COURSE).andExpect(status().isNotFound());
            patchCourse(ADMIN, C01_COURSE, "{\"endDate\":\"2026-12-30\"}").andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("복원: 목록으로 돌아오고 할 일·처리 기록은 보관 전 그대로, 감사 로그 1건")
        void restoreArchived() throws Exception {
            addLog("COMPLETE");
            deleteCourse(ADMIN, C01_COURSE).andExpect(jsonPath("$.result").value("ARCHIVED"));
            List<Map<String, Object>> before = jdbc.sql(
                    "SELECT id, status, due_date FROM task WHERE course_id = 2 ORDER BY id").query().listOfRows();

            restore(ADMIN, C01_COURSE)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(C01_COURSE))
                    .andExpect(jsonPath("$.externalKey").value("C01"))
                    .andExpect(jsonPath("$.assignees['영역 1'][0].email").value("user02@example.com"));

            assertThat(count("SELECT count(*) FROM course WHERE id = 2 AND deleted_at IS NULL AND deleted_by IS NULL"))
                    .isEqualTo(1);
            assertThat(jdbc.sql("SELECT id, status, due_date FROM task WHERE course_id = 2 ORDER BY id")
                    .query().listOfRows()).isEqualTo(before);
            assertThat(count("SELECT count(*) FROM completion_log")).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'COURSE_RESTORE' AND target_id = 2"))
                    .isEqualTo(1);
            list(ADMIN).andExpect(jsonPath("$.total").value(2));
            mvc.perform(get("/api/courses/{id}", C01_COURSE).cookie(loginAs(ADMIN))).andExpect(status().isOk());
        }

        @Test
        @DisplayName("오류: 보관 안 된 과정 복원 409 COURSE_NOT_ARCHIVED, 없는 과정 404")
        void errors() throws Exception {
            restore(ADMIN, COURSE_1)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("COURSE_NOT_ARCHIVED"));
            restore(ADMIN, 999).andExpect(status().isNotFound());
            deleteCourse(ADMIN, 999).andExpect(status().isNotFound());
            // 처음부터 보관돼 있던 과정은 복원 가능
            restore(ADMIN, ARCHIVED_COURSE).andExpect(status().isOk());
            assertThat(count("SELECT count(*) FROM audit_log WHERE action IN ('COURSE_DELETE', 'COURSE_RESTORE')"))
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("관리자만: 리더·담당자는 403, 아무것도 바뀌지 않음")
        void adminOnly() throws Exception {
            for (String who : List.of(ORG_LEADER, AREA_LEADER, ASSIGNEE)) {
                deleteCourse(who, COURSE_1).andExpect(status().isForbidden());
                restore(who, ARCHIVED_COURSE).andExpect(status().isForbidden());
            }
            assertThat(count("SELECT count(*) FROM course WHERE deleted_at IS NULL")).isEqualTo(2);
            assertThat(count("SELECT count(*) FROM audit_log")).isZero();
        }
    }
}
