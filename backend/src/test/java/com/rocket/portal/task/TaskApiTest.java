package com.rocket.portal.task;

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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.oneOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 할 일 상세 API (02-tasks.md GET /api/tasks/{id}, 질의응답 10·15·16·17·20·21·22번).
 * 오늘은 2026-11-09(월) KST.
 * <pre>
 * 조직 단위 1 · 2 · 3(폐쇄)      영역 1(다른 영역 열람 N) · 영역 2(열람 Y)
 * 과정 1 (조직 1)  영역 1 담당 user01, 영역 2 담당 user02
 * 과정 2 (조직 3, 폐쇄)  영역 1 담당 user01
 * 과정 3 (조직 2)  담당자 없음 (P01·P02)
 * </pre>
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + TaskApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TaskApiTest.ClockOverride.class})
class TaskApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");

    private static final long COURSE_1 = 1, COURSE_CLOSED = 2, COURSE_ORG2 = 3;
    private static final long T_REVIEW = 1, T_AREA2 = 2, T_ALWAYS = 3, T_NO_AREA = 4;
    private static final String ADMIN = "admin01@example.com", ORG_LEADER = "lead01@example.com",
            OTHER_AREA_LEADER = "alead02@example.com", OTHER_ORG_LEADER = "lead02@example.com",
            USER01 = "user01@example.com", USER02 = "user02@example.com";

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
                INSERT INTO org_unit (name, sort_order, is_public) VALUES
                    ('조직 단위 1', 1, false), ('조직 단위 2', 2, false), ('조직 단위 3 (폐쇄)', 3, true);
                INSERT INTO area (code, name, sort_order, allow_cross_area_view) VALUES
                    ('area1', '영역 1', 1, false), ('area2', '영역 2', 2, true);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('alead02@example.com', '영역 리더 2', 'ACTIVE', 2),
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('user02@example.com', '담당자 2', 'ACTIVE', 1),
                    ('lead02@example.com', '리더 2', 'ACTIVE', 2);
                INSERT INTO user_area (user_id, area_id) VALUES (4, 1), (5, 2);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1),
                    (3, 'LEADER', 'AREA', 2),
                    (4, 'ASSIGNEE', NULL, NULL),
                    (5, 'ASSIGNEE', NULL, NULL),
                    (6, 'LEADER', 'ORG_UNIT', 2);
                INSERT INTO business (name) VALUES ('사업 1');
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, tags, base_date_type,
                                           requires_leader_check, performer, system_name, sort_order) VALUES
                    (1, 'T1', '확인 필요 할 일', '준비', 1, '["행정"]', 'START_DATE', true, '담당자', '시스템 B', 1),
                    (1, 'T2', '영역 2 할 일', '운영', 2, '[]', 'END_DATE', false, NULL, NULL, 2),
                    (1, 'TA', '상시 할 일', '상시', 1, '[]', 'ALWAYS', false, NULL, NULL, 3),
                    (1, 'TN', '공통 할 일', '종료', NULL, '[]', 'END_DATE', false, NULL, NULL, 4);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days) VALUES
                    (1, 'DEFAULT', '', 0), (2, 'DEFAULT', '', 0), (4, 'DEFAULT', '', 0);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 20, 'SHORT', 1),
                           (1, 'C-CLOSED', '폐쇄 과정', '2026-11-02', '2026-12-31', 20, 'SHORT', 3),
                           (1, 'C-ORG2', '조직 2 과정', '2026-11-02', '2026-12-31', 20, 'SHORT', 2);
                INSERT INTO course_area_manager (course_id, area_id, email, user_id) VALUES
                    (1, 1, 'user01@example.com', 4),
                    (1, 2, 'user02@example.com', 5),
                    (2, 1, 'user01@example.com', 4);
                """).update();
        taskGeneration.generateForNewCourse(COURSE_1);
        taskGeneration.generateForNewCourse(COURSE_CLOSED);
        taskGeneration.generateForNewCourse(COURSE_ORG2);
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

    private ResultActions detail(String as, long taskId) throws Exception {
        return mvc.perform(get("/api/tasks/{id}", taskId).cookie(loginAs(as)));
    }

    private ResultActions action(String as, long taskId, String action, String body) throws Exception {
        return action(loginAs(as), taskId, action, body);
    }

    private ResultActions action(Cookie session, long taskId, String action, String body) throws Exception {
        var request = post("/api/tasks/{id}/" + action, taskId).cookie(session).with(xsrf());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private int logCount(long taskId) {
        return jdbc.sql("SELECT count(*) FROM completion_log WHERE task_id = :id").param("id", taskId)
                .query(Integer.class).single();
    }

    private long taskId(long courseId, long templateId) {
        return jdbc.sql("SELECT id FROM task WHERE course_id = :c AND template_id = :t AND status <> 'OBSOLETE'")
                .param("c", courseId).param("t", templateId).query(Long.class).single();
    }

    /** 담당자가 완료한 상태로 만든다 (처리 기록 + task 캐시) */
    private void completedByUser01(long taskId) {
        jdbc.sql("""
                UPDATE task SET status = 'DONE', completed_by = 4, completed_at = '2026-11-05T01:00:00Z' WHERE id = :id;
                INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at, memo)
                    VALUES (:id, 'COMPLETE', 4, 'ASSIGNEE', '2026-11-05T01:00:00Z', '자료 첨부함');
                """).param("id", taskId).update();
    }

    private void reviewedByLeader(long taskId) {
        jdbc.sql("""
                UPDATE task SET reviewed_by = 2, reviewed_at = '2026-11-06T02:00:00Z' WHERE id = :id;
                INSERT INTO completion_log (task_id, action, actor_id, actor_role, acted_at, memo)
                    VALUES (:id, 'REVIEW', 2, 'LEADER', '2026-11-06T02:00:00Z', '');
                """).param("id", taskId).update();
    }

    // ------------------------------------------------------------------ 상세

    @Nested
    @DisplayName("담당자")
    class Assignee {

        @Test
        @DisplayName("자기 영역 할 일: 상세 값과 완료 버튼")
        void ownTask() throws Exception {
            detail(USER01, taskId(COURSE_1, T_REVIEW))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.courseId").value(COURSE_1))
                    .andExpect(jsonPath("$.courseKey").value("C-1"))
                    .andExpect(jsonPath("$.courseName").value("과정 1"))
                    .andExpect(jsonPath("$.templateKey").value("T1"))
                    .andExpect(jsonPath("$.name").value("확인 필요 할 일"))
                    .andExpect(jsonPath("$.stage").value("준비"))
                    .andExpect(jsonPath("$.area").value("영역 1"))
                    .andExpect(jsonPath("$.tags", contains("행정")))
                    .andExpect(jsonPath("$.cycleNo").value(0))
                    .andExpect(jsonPath("$.baseDate").value("2026-11-02"))
                    .andExpect(jsonPath("$.offsetDays").value(0))
                    .andExpect(jsonPath("$.rawDate").value("2026-11-02"))
                    .andExpect(jsonPath("$.dueDate").value("2026-11-02"))
                    .andExpect(jsonPath("$.shiftReason").value(nullValue()))
                    .andExpect(jsonPath("$.status").value("OVERDUE"))
                    .andExpect(jsonPath("$.reviewRequired").value(true))
                    .andExpect(jsonPath("$.isDone").value(false))
                    .andExpect(jsonPath("$.isConfirmed").value(false))
                    .andExpect(jsonPath("$.needsAttention").value(false))
                    .andExpect(jsonPath("$.assignees.length()").value(1))
                    .andExpect(jsonPath("$.assignees[0].email").value(USER01))
                    .andExpect(jsonPath("$.assignees[0].name").value("담당자 1"))
                    .andExpect(jsonPath("$.performer").value("담당자"))
                    .andExpect(jsonPath("$.system").value("시스템 B"))
                    .andExpect(jsonPath("$.linkedDocument").value(nullValue()))
                    .andExpect(jsonPath("$.logs", empty()))
                    .andExpect(jsonPath("$.permissions.canComplete").value(true))
                    .andExpect(jsonPath("$.permissions.canCancel").value(false))
                    .andExpect(jsonPath("$.permissions.canConfirm").value(false))
                    .andExpect(jsonPath("$.permissions.canCancelReview").value(false))
                    .andExpect(jsonPath("$.permissions.canMemo").value(false));
        }

        @Test
        @DisplayName("다른 영역 할 일: 내 영역이 열람 N 이면 403 OUT_OF_SCOPE")
        void otherAreaHidden() throws Exception {
            detail(USER01, taskId(COURSE_1, T_AREA2))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"))
                    .andExpect(jsonPath("$.error.message").value("담당 범위 밖의 할 일입니다."));
        }

        @Test
        @DisplayName("다른 영역 할 일: 내 영역이 열람 Y 면 보기만 (완료 불가)")
        void otherAreaViewOnly() throws Exception {
            detail(USER02, taskId(COURSE_1, T_REVIEW))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.permissions.canComplete").value(false));
        }

        @Test
        @DisplayName("영역 없는 할 일: 과정 담당자 모두가 담당, 누구나 완료 가능")
        void noArea() throws Exception {
            detail(USER02, taskId(COURSE_1, T_NO_AREA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.area").value(nullValue()))
                    .andExpect(jsonPath("$.assignees[*].email", contains(USER01, USER02)))
                    .andExpect(jsonPath("$.permissions.canComplete").value(true));
        }

        @Test
        @DisplayName("상시 업무: 마감 없음, 메모만 (24번)")
        void always() throws Exception {
            detail(USER01, taskId(COURSE_1, T_ALWAYS))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ALWAYS"))
                    .andExpect(jsonPath("$.dueDate").value(nullValue()))
                    .andExpect(jsonPath("$.permissions.canComplete").value(false))
                    .andExpect(jsonPath("$.permissions.canMemo").value(true));
        }

        @Test
        @DisplayName("폐쇄된 조직의 과정은 담당자라도 403 (17번)")
        void closedOrg() throws Exception {
            detail(USER01, taskId(COURSE_CLOSED, T_REVIEW))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));
        }
    }

    @Nested
    @DisplayName("완료·확인 기록이 있는 할 일")
    class WithLogs {

        @Test
        @DisplayName("담당자 완료 뒤: 확인 대기, 리더는 확인·취소 가능, 기록은 KST")
        void awaitingReview() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);

            detail(ORG_LEADER, id)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AWAITING_REVIEW"))
                    .andExpect(jsonPath("$.isDone").value(true))
                    .andExpect(jsonPath("$.isConfirmed").value(false))
                    .andExpect(jsonPath("$.logs.length()").value(1))
                    .andExpect(jsonPath("$.logs[0].action").value("COMPLETE"))
                    .andExpect(jsonPath("$.logs[0].actor.email").value(USER01))
                    .andExpect(jsonPath("$.logs[0].actor.name").value("담당자 1"))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ASSIGNEE"))
                    .andExpect(jsonPath("$.logs[0].onBehalfOf").value(nullValue()))
                    .andExpect(jsonPath("$.logs[0].at").value("2026-11-05T10:00:00+09:00"))
                    .andExpect(jsonPath("$.logs[0].memo").value("자료 첨부함"))
                    .andExpect(jsonPath("$.permissions.canComplete").value(false))
                    .andExpect(jsonPath("$.permissions.canCancel").value(true))
                    .andExpect(jsonPath("$.permissions.canConfirm").value(true))
                    .andExpect(jsonPath("$.permissions.canCancelReview").value(false));

            // 담당자 본인은 취소할 수 없다 (한 단계 위만)
            detail(USER01, id)
                    .andExpect(jsonPath("$.permissions.canCancel").value(false));
        }

        @Test
        @DisplayName("리더 확인 뒤: 리더는 취소 불가, 관리자만 완료 취소·확인 취소 (22번)")
        void reviewed() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            reviewedByLeader(id);

            detail(ORG_LEADER, id)
                    .andExpect(jsonPath("$.status").value("DONE"))
                    .andExpect(jsonPath("$.isConfirmed").value(true))
                    .andExpect(jsonPath("$.logs[*].action", contains("REVIEW", "COMPLETE")))
                    .andExpect(jsonPath("$.permissions.canCancel").value(false))
                    .andExpect(jsonPath("$.permissions.canConfirm").value(false))
                    .andExpect(jsonPath("$.permissions.canCancelReview").value(false));

            detail(ADMIN, id)
                    .andExpect(jsonPath("$.permissions.canCancel").value(true))
                    .andExpect(jsonPath("$.permissions.canCancelReview").value(true));
        }
    }

    @Nested
    @DisplayName("리더 범위 (10·15·16번)")
    class LeaderScope {

        @Test
        @DisplayName("폐쇄된 조직의 과정은 다른 조직 리더도 확인까지")
        void closedOrgAnyLeader() throws Exception {
            long id = taskId(COURSE_CLOSED, T_REVIEW);
            completedByUser01(id);
            detail(OTHER_ORG_LEADER, id)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.permissions.canConfirm").value(true));
        }

        @Test
        @DisplayName("다른 조직 과정: 내 영역이 아니면 403, 내 영역이면 대신 완료까지")
        void areaLeaderOtherOrg() throws Exception {
            detail(OTHER_AREA_LEADER, taskId(COURSE_1, T_REVIEW))
                    .andExpect(status().isForbidden());
            detail(OTHER_AREA_LEADER, taskId(COURSE_1, T_AREA2))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.permissions.canComplete").value(true));
        }

        @Test
        @DisplayName("다른 조직 리더는 일반 과정을 볼 수 없다")
        void otherOrgLeader() throws Exception {
            detail(OTHER_ORG_LEADER, taskId(COURSE_1, T_REVIEW))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("완료 POST /api/tasks/{id}/complete (11·18·20번)")
    class Complete {

        @Test
        @DisplayName("담당자 완료: 기록(담당자, 메모)이 남고 확인이 필요한 할 일은 확인 대기")
        void byAssignee() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            action(USER01, id, "complete", "{\"memo\":\"자료 첨부함\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AWAITING_REVIEW"))
                    .andExpect(jsonPath("$.isDone").value(true))
                    .andExpect(jsonPath("$.logs.length()").value(1))
                    .andExpect(jsonPath("$.logs[0].action").value("COMPLETE"))
                    .andExpect(jsonPath("$.logs[0].actor.email").value(USER01))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ASSIGNEE"))
                    .andExpect(jsonPath("$.logs[0].onBehalfOf").value(nullValue()))
                    .andExpect(jsonPath("$.logs[0].at").value("2026-11-09T09:00:00+09:00"))
                    .andExpect(jsonPath("$.logs[0].memo").value("자료 첨부함"))
                    .andExpect(jsonPath("$.permissions.canComplete").value(false));

            var row = jdbc.sql("SELECT status, completed_by FROM task WHERE id = :id").param("id", id).query().singleRow();
            assertThat(row).containsEntry("status", "DONE").containsEntry("completed_by", 4L);
            // 감사 로그도 같은 트랜잭션에서 1건 (메모 내용은 처리 기록에만, 여기엔 있었는지만)
            var audit = jdbc.sql("""
                            SELECT actor_id, changes ->> 'actorRole' AS role, changes ->> 'withMemo' AS with_memo,
                                   changes::text AS changes
                              FROM audit_log WHERE action = 'TASK_COMPLETE' AND target_type = 'TASK' AND target_id = :id""")
                    .param("id", id).query().singleRow();
            assertThat(audit).containsEntry("actor_id", 4L).containsEntry("role", "ASSIGNEE")
                    .containsEntry("with_memo", "true");
            assertThat((String) audit.get("changes")).doesNotContain("자료 첨부함");
        }

        @Test
        @DisplayName("본문 없이 보내도 된다")
        void withoutBody() throws Exception {
            action(USER01, taskId(COURSE_1, T_NO_AREA), "complete", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DONE"))
                    .andExpect(jsonPath("$.logs[0].memo").value(nullValue()));
        }

        @Test
        @DisplayName("리더가 대신 완료: 역할 LEADER, onBehalfOf 에 그 영역 담당자")
        void onBehalf() throws Exception {
            action(ORG_LEADER, taskId(COURSE_1, T_AREA2), "complete", "{}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logs[0].actorRole").value("LEADER"))
                    .andExpect(jsonPath("$.logs[0].onBehalfOf.email").value(USER02))
                    .andExpect(jsonPath("$.logs[0].onBehalfOf.name").value("담당자 2"));
        }

        @Test
        @DisplayName("담당자가 없는 영역은 리더가 완료하고 onBehalfOf 는 비운다 (20번)")
        void noAssigneeArea() throws Exception {
            jdbc.sql("DELETE FROM course_area_manager WHERE course_id = 1 AND area_id = 2").update();
            action(ADMIN, taskId(COURSE_1, T_AREA2), "complete", "{}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ADMIN"))
                    .andExpect(jsonPath("$.logs[0].onBehalfOf").value(nullValue()));
        }

        @Test
        @DisplayName("이미 완료 → 409 TASK_ALREADY_DONE")
        void alreadyDone() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(ORG_LEADER, id, "complete", "{}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALREADY_DONE"))
                    .andExpect(jsonPath("$.error.message").value("이미 완료된 할 일입니다."));
            // 실패한 처리는 감사 로그를 남기지 않는다
            assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Integer.class).single()).isZero();
        }

        @Test
        @DisplayName("보기만 되는 다른 영역 할 일 → 403 FORBIDDEN")
        void viewOnly() throws Exception {
            action(USER02, taskId(COURSE_1, T_REVIEW), "complete", "{}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.error.message").value("완료 권한이 없습니다."));
        }

        @Test
        @DisplayName("상시 업무 → 409 TASK_ALWAYS_OPEN")
        void always() throws Exception {
            action(USER01, taskId(COURSE_1, T_ALWAYS), "complete", "{}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALWAYS_OPEN"))
                    .andExpect(jsonPath("$.error.message").value("상시 업무는 완료할 수 없습니다. 메모를 남겨주세요."));
        }

        @Test
        @DisplayName("두 사람이 동시에 완료하면 하나만 성공하고 나머지는 409, 기록도 1건")
        void concurrent() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            Cookie assignee = loginAs(USER01);
            Cookie leader = loginAs(ORG_LEADER);

            CountDownLatch start = new CountDownLatch(1);
            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                List<Future<Integer>> results = new ArrayList<>();
                for (Cookie session : List.of(assignee, leader)) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return action(session, id, "complete", "{}").andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> f : results) {
                    statuses.add(f.get(30, TimeUnit.SECONDS));
                }
                assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            }
            assertThat(logCount(id)).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("완료 취소 POST /api/tasks/{id}/cancel (22번)")
    class Cancel {

        @Test
        @DisplayName("담당자의 완료는 리더가 취소: 미완료로, 원래 기록은 두고 취소 기록을 더함")
        void leaderCancelsAssignee() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(ORG_LEADER, id, "cancel", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("OVERDUE"))
                    .andExpect(jsonPath("$.isDone").value(false))
                    .andExpect(jsonPath("$.logs[*].action", contains("CANCEL", "COMPLETE")))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("LEADER"))
                    .andExpect(jsonPath("$.permissions.canComplete").value(true));

            var row = jdbc.sql("SELECT status, completed_by, completed_at FROM task WHERE id = :id").param("id", id)
                    .query().singleRow();
            assertThat(row).containsEntry("status", "TODO").containsEntry("completed_by", null)
                    .containsEntry("completed_at", null);
            assertThat(jdbc.sql("""
                            SELECT count(*) FROM audit_log
                             WHERE action = 'TASK_CANCEL' AND target_id = :id AND actor_id = 2""")
                    .param("id", id).query(Integer.class).single()).isEqualTo(1);
        }

        @Test
        @DisplayName("담당자는 자기 완료를 취소할 수 없다 → 403")
        void assigneeCannot() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(USER01, id, "cancel", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.message").value("취소 권한이 없습니다."));
        }

        @Test
        @DisplayName("리더가 확인한 뒤에는 관리자만 취소, 확인도 함께 풀림")
        void reviewedNeedsAdmin() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            reviewedByLeader(id);
            action(ORG_LEADER, id, "cancel", null).andExpect(status().isForbidden());

            action(ADMIN, id, "cancel", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.isConfirmed").value(false))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ADMIN"));
            var row = jdbc.sql("SELECT reviewed_by, reviewed_at FROM task WHERE id = :id").param("id", id)
                    .query().singleRow();
            assertThat(row).containsEntry("reviewed_by", null).containsEntry("reviewed_at", null);
        }

        @Test
        @DisplayName("리더가 대신 한 완료는 관리자만 취소")
        void leaderCompletionNeedsAdmin() throws Exception {
            long id = taskId(COURSE_1, T_AREA2);
            action(ORG_LEADER, id, "complete", "{}").andExpect(status().isOk());
            action(ORG_LEADER, id, "cancel", null).andExpect(status().isForbidden());
            action(ADMIN, id, "cancel", null).andExpect(status().isOk());
        }

        @Test
        @DisplayName("취소하면 마감은 지금 일정으로 다시 계산되고 확인 필요 표시는 풀린다")
        void replansAndClearsAttention() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            jdbc.sql("UPDATE task SET due_date = '2026-10-01', needs_attention = true WHERE id = :id").param("id", id).update();

            action(ORG_LEADER, id, "cancel", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.dueDate").value("2026-11-02"))
                    .andExpect(jsonPath("$.needsAttention").value(false));
        }

        @Test
        @DisplayName("템플릿이 사용 안 함이면 취소한 할 일은 없어진 할 일(OBSOLETE)이 된다")
        void inactiveTemplate() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            jdbc.sql("UPDATE task_template SET is_active = false WHERE id = :t").param("t", T_REVIEW).update();

            action(ADMIN, id, "cancel", null).andExpect(status().isOk());
            assertThat(jdbc.sql("SELECT status FROM task WHERE id = :id").param("id", id).query(String.class).single())
                    .isEqualTo("OBSOLETE");
            detail(ADMIN, id).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("완료 상태가 아니면 409 TASK_NOT_DONE, 상시 업무는 409 TASK_ALWAYS_OPEN")
        void conflicts() throws Exception {
            action(ADMIN, taskId(COURSE_1, T_REVIEW), "cancel", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_DONE"))
                    .andExpect(jsonPath("$.error.message").value("완료 상태가 아닙니다."));
            action(ADMIN, taskId(COURSE_1, T_ALWAYS), "cancel", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALWAYS_OPEN"))
                    .andExpect(jsonPath("$.error.message").value("상시 업무는 완료·취소·확인 대상이 아닙니다. 메모를 남겨주세요."));
        }
    }

    @Nested
    @DisplayName("리더 확인 POST /api/tasks/{id}/review (10·15·16·21번)")
    class Review {

        @Test
        @DisplayName("리더 확인: 완료는 그대로, 확인 기록(LEADER)이 남고 상태는 DONE")
        void byLeader() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(ORG_LEADER, id, "review", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DONE"))
                    .andExpect(jsonPath("$.isDone").value(true))
                    .andExpect(jsonPath("$.isConfirmed").value(true))
                    .andExpect(jsonPath("$.logs[*].action", contains("REVIEW", "COMPLETE")))
                    .andExpect(jsonPath("$.logs[0].actor.email").value(ORG_LEADER))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("LEADER"))
                    .andExpect(jsonPath("$.permissions.canConfirm").value(false));

            var row = jdbc.sql("SELECT status, reviewed_by FROM task WHERE id = :id").param("id", id).query().singleRow();
            assertThat(row).containsEntry("status", "DONE").containsEntry("reviewed_by", 2L);
        }

        @Test
        @DisplayName("미완료 · 확인 대상 아님 · 이미 확인 → 409 TASK_NOT_CONFIRMABLE")
        void notConfirmable() throws Exception {
            long reviewTask = taskId(COURSE_1, T_REVIEW);
            action(ORG_LEADER, reviewTask, "review", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_CONFIRMABLE"))
                    .andExpect(jsonPath("$.error.message").value("확인할 수 없는 할 일입니다."));

            long noReview = taskId(COURSE_1, T_AREA2);
            action(ORG_LEADER, noReview, "complete", "{}").andExpect(status().isOk());
            action(ORG_LEADER, noReview, "review", null).andExpect(status().isConflict());

            completedByUser01(reviewTask);
            reviewedByLeader(reviewTask);
            action(ADMIN, reviewTask, "review", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_CONFIRMABLE"));
        }

        @Test
        @DisplayName("담당자는 확인할 수 없다 → 403 OUT_OF_SCOPE")
        void assigneeCannot() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(USER01, id, "review", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"))
                    .andExpect(jsonPath("$.error.message").value("담당 범위 밖의 할 일입니다."));
        }

        @Test
        @DisplayName("폐쇄된 조직의 과정은 다른 조직 리더도 확인한다 (10·15번)")
        void closedOrg() throws Exception {
            long id = taskId(COURSE_CLOSED, T_REVIEW);
            completedByUser01(id);
            action(OTHER_ORG_LEADER, id, "review", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.isConfirmed").value(true));
        }

        @Test
        @DisplayName("상시 업무 → 409 TASK_ALWAYS_OPEN")
        void always() throws Exception {
            action(ORG_LEADER, taskId(COURSE_1, T_ALWAYS), "review", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALWAYS_OPEN"));
        }
    }

    @Nested
    @DisplayName("리더 확인 취소 POST /api/tasks/{id}/review/cancel")
    class ReviewCancel {

        @Test
        @DisplayName("관리자: 확인만 풀리고 완료는 그대로 → 다시 확인 대기")
        void byAdmin() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            reviewedByLeader(id);
            action(ADMIN, id, "review/cancel", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("AWAITING_REVIEW"))
                    .andExpect(jsonPath("$.isDone").value(true))
                    .andExpect(jsonPath("$.isConfirmed").value(false))
                    .andExpect(jsonPath("$.logs[*].action", contains("REVIEW_CANCEL", "REVIEW", "COMPLETE")))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ADMIN"));

            var row = jdbc.sql("SELECT status, reviewed_by FROM task WHERE id = :id").param("id", id).query().singleRow();
            assertThat(row).containsEntry("status", "DONE").containsEntry("reviewed_by", null);
        }

        @Test
        @DisplayName("리더는 확인 취소 불가 → 403, 확인 전이면 409 TASK_NOT_CONFIRMED")
        void rules() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(ADMIN, id, "review/cancel", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_CONFIRMED"))
                    .andExpect(jsonPath("$.error.message").value("확인된 할 일이 아닙니다."));

            reviewedByLeader(id);
            action(ORG_LEADER, id, "review/cancel", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.error.message").value("확인 취소 권한이 없습니다."));
        }
    }

    @Nested
    @DisplayName("확인 필요 해결 POST /api/tasks/{id}/attention/resolve (23·26번, 운영 측 요청)")
    class ResolveAttention {

        /** 담당자가 완료했는데 바뀐 템플릿·일정과 맞지 않아 확인 필요가 된 상태 */
        private long flagged(long courseId) {
            long id = taskId(courseId, T_REVIEW);
            completedByUser01(id);
            jdbc.sql("UPDATE task SET needs_attention = true WHERE id = :id").param("id", id).update();
            return id;
        }

        private boolean needsAttention(long id) {
            return jdbc.sql("SELECT needs_attention FROM task WHERE id = :id").param("id", id).query(Boolean.class).single();
        }

        @Test
        @DisplayName("리더: 표시만 꺼지고 완료는 그대로, 처리 기록(ATTENTION_RESOLVE + 메모)·감사 로그가 남음")
        void byLeader() throws Exception {
            long id = flagged(COURSE_1);
            detail(ORG_LEADER, id)
                    .andExpect(jsonPath("$.needsAttention").value(true))
                    .andExpect(jsonPath("$.permissions.canResolveAttention").value(true));

            action(ORG_LEADER, id, "attention/resolve", "{\"memo\":\"기록 확인함\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.needsAttention").value(false))
                    .andExpect(jsonPath("$.isDone").value(true))
                    .andExpect(jsonPath("$.status").value("AWAITING_REVIEW"))          // 리더 확인과는 별개
                    .andExpect(jsonPath("$.permissions.canResolveAttention").value(false))
                    .andExpect(jsonPath("$.logs[*].action", contains("ATTENTION_RESOLVE", "COMPLETE")))
                    .andExpect(jsonPath("$.logs[0].actor.email").value(ORG_LEADER))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("LEADER"))
                    .andExpect(jsonPath("$.logs[0].memo").value("기록 확인함"));

            var row = jdbc.sql("SELECT status, completed_by, needs_attention FROM task WHERE id = :id")
                    .param("id", id).query().singleRow();
            assertThat(row).containsEntry("status", "DONE").containsEntry("completed_by", 4L)
                    .containsEntry("needs_attention", false);
            assertThat(jdbc.sql("""
                    SELECT count(*) FROM audit_log
                     WHERE action = 'TASK_ATTENTION_RESOLVE' AND target_type = 'TASK' AND target_id = :id AND actor_id = 2""")
                    .param("id", id).query(Integer.class).single()).isEqualTo(1);
        }

        @Test
        @DisplayName("관리자: 본문 없이도 됨 (메모 없음). 리더 확인된 할 일도 확인은 그대로")
        void byAdminWithoutBody() throws Exception {
            long id = flagged(COURSE_1);
            reviewedByLeader(id);
            action(ADMIN, id, "attention/resolve", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.needsAttention").value(false))
                    .andExpect(jsonPath("$.isConfirmed").value(true))
                    .andExpect(jsonPath("$.logs[0].action").value("ATTENTION_RESOLVE"))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ADMIN"))
                    .andExpect(jsonPath("$.logs[0].memo").value(nullValue()));
        }

        @Test
        @DisplayName("폐쇄된 조직의 과정은 다른 조직 리더도 해결 (10·15번, 확인 범위와 같음)")
        void closedOrg() throws Exception {
            long id = flagged(COURSE_CLOSED);
            action(OTHER_ORG_LEADER, id, "attention/resolve", null).andExpect(status().isOk());
            assertThat(needsAttention(id)).isFalse();
        }

        @Test
        @DisplayName("확인 필요가 아니면 409, 이미 해결했으면 409 TASK_NOT_NEEDS_ATTENTION, 상시 업무 409 TASK_ALWAYS_OPEN")
        void conflicts() throws Exception {
            long id = taskId(COURSE_1, T_REVIEW);
            completedByUser01(id);
            action(ADMIN, id, "attention/resolve", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_NEEDS_ATTENTION"))
                    .andExpect(jsonPath("$.error.message").value("확인 필요 항목이 아닙니다."));

            long flaggedId = flagged(COURSE_ORG2);
            action(ADMIN, flaggedId, "attention/resolve", null).andExpect(status().isOk());
            action(ADMIN, flaggedId, "attention/resolve", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_NEEDS_ATTENTION"));
            assertThat(logCount(flaggedId)).isEqualTo(2);                         // 완료 + 해결 한 번

            action(ADMIN, taskId(COURSE_1, T_ALWAYS), "attention/resolve", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALWAYS_OPEN"));
        }

        @Test
        @DisplayName("담당자 403 FORBIDDEN, 보기만 되는 영역 리더 403 OUT_OF_SCOPE (23번 → 16번 표)")
        void forbidden() throws Exception {
            long id = flagged(COURSE_1);
            action(USER01, id, "attention/resolve", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.error.message").value("확인 필요 해결 권한이 없습니다."));

            long orgTwo = flagged(COURSE_ORG2);                                    // 조직 2 의 영역 1 → 영역 2 리더는 보기만
            action(OTHER_AREA_LEADER, orgTwo, "attention/resolve", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));

            assertThat(needsAttention(id)).isTrue();
            assertThat(needsAttention(orgTwo)).isTrue();
            assertThat(logCount(id)).isEqualTo(1);
        }

        @Test
        @DisplayName("목록 canResolveAttention: 확인 필요 + 확인 범위만 true. 담당자·보기만 되는 리더는 false")
        void listFlag() throws Exception {
            flagged(COURSE_ORG2);
            mvc.perform(get("/api/tasks").cookie(loginAs(OTHER_ORG_LEADER)).param("scope", "leader")
                            .param("courseId", String.valueOf(COURSE_ORG2)).param("done", "true"))
                    .andExpect(jsonPath("$.items[0].needsAttention").value(true))
                    .andExpect(jsonPath("$.items[0].canResolveAttention").value(true));
            mvc.perform(get("/api/tasks").cookie(loginAs(OTHER_AREA_LEADER)).param("scope", "leader")
                            .param("courseId", String.valueOf(COURSE_ORG2)).param("done", "true"))
                    .andExpect(jsonPath("$.items[0].needsAttention").value(true))
                    .andExpect(jsonPath("$.items[0].canResolveAttention").value(false));

            flagged(COURSE_1);
            mvc.perform(get("/api/tasks/my").cookie(loginAs(USER01)).param("done", "true"))
                    .andExpect(jsonPath("$.items[0].needsAttention").value(true))      // 담당자도 표시는 봄
                    .andExpect(jsonPath("$.items[0].canResolveAttention").value(false));
            mvc.perform(get("/api/tasks").cookie(loginAs(ORG_LEADER)).param("scope", "leader").param("done", "false"))
                    .andExpect(jsonPath("$.items[*].canResolveAttention", everyItem(is(false))));
        }
    }

    @Nested
    @DisplayName("리더 확인 일괄 POST /api/tasks/review")
    class BulkReview {

        private ResultActions bulk(String as, String body) throws Exception {
            return mvc.perform(post("/api/tasks/review").cookie(loginAs(as)).with(xsrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body));
        }

        @Test
        @DisplayName("일부 실패해도 200, 성공한 건은 반영, 실패는 단건과 같은 코드. 같은 ID 는 한 번만")
        void partial() throws Exception {
            long ok = taskId(COURSE_1, T_REVIEW);
            long notDone = taskId(COURSE_1, T_NO_AREA);
            long outOfScope = taskId(COURSE_ORG2, T_REVIEW);
            completedByUser01(ok);
            completedByUser01(outOfScope);

            bulk(ORG_LEADER, "{\"taskIds\":[" + ok + "," + notDone + "," + outOfScope + ",99999," + ok + "]}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.succeeded", contains((int) ok)))
                    .andExpect(jsonPath("$.failed.length()").value(3))
                    .andExpect(jsonPath("$.failed[0].id").value(notDone))
                    .andExpect(jsonPath("$.failed[0].code").value("TASK_NOT_CONFIRMABLE"))
                    .andExpect(jsonPath("$.failed[1].id").value(outOfScope))
                    .andExpect(jsonPath("$.failed[1].code").value("OUT_OF_SCOPE"))
                    .andExpect(jsonPath("$.failed[2].id").value(99999))
                    .andExpect(jsonPath("$.failed[2].code").value("NOT_FOUND"));

            assertThat(jdbc.sql("SELECT reviewed_by FROM task WHERE id = :id").param("id", ok).query(Long.class).single())
                    .isEqualTo(2L);
            assertThat(logCount(ok)).isEqualTo(2);   // COMPLETE + REVIEW 1건
        }

        @Test
        @DisplayName("담당자 → 403, 빈 목록 → 400")
        void rules() throws Exception {
            bulk(USER01, "{\"taskIds\":[1]}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            bulk(ORG_LEADER, "{\"taskIds\":[]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }
    }

    @Nested
    @DisplayName("내 할 일 GET /api/tasks/my (17·19·20·24번)")
    class MyTasks {

        private ResultActions my(String as, String... params) throws Exception {
            var request = get("/api/tasks/my").cookie(loginAs(as));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mvc.perform(request);
        }

        @Test
        @DisplayName("내 영역 할 일만, 마감순·상시 맨 뒤, 폐쇄된 조직 과정은 빠짐, 목록 필드")
        void ownArea() throws Exception {
            my(USER01)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(3))
                    .andExpect(jsonPath("$.page").value(1))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1", "TN", "TA")))
                    .andExpect(jsonPath("$.items[0].courseKey").value("C-1"))
                    .andExpect(jsonPath("$.items[0].courseName").value("과정 1"))
                    .andExpect(jsonPath("$.items[0].name").value("확인 필요 할 일"))
                    .andExpect(jsonPath("$.items[0].stage").value("준비"))
                    .andExpect(jsonPath("$.items[0].area").value("영역 1"))
                    .andExpect(jsonPath("$.items[0].tags", contains("행정")))
                    .andExpect(jsonPath("$.items[0].rawDate").value("2026-11-02"))
                    .andExpect(jsonPath("$.items[0].dueDate").value("2026-11-02"))
                    .andExpect(jsonPath("$.items[0].status").value("OVERDUE"))
                    .andExpect(jsonPath("$.items[0].reviewRequired").value(true))
                    .andExpect(jsonPath("$.items[0].isDone").value(false))
                    .andExpect(jsonPath("$.items[0].isConfirmed").value(false))
                    .andExpect(jsonPath("$.items[0].assignees[0].email").value(USER01))
                    .andExpect(jsonPath("$.items[0].assignees[0].name").value("담당자 1"))
                    .andExpect(jsonPath("$.items[1].area").value(nullValue()))
                    .andExpect(jsonPath("$.items[1].assignees[*].email", contains(USER01, USER02)))
                    .andExpect(jsonPath("$.items[2].status").value("ALWAYS"))
                    .andExpect(jsonPath("$.items[2].dueDate").value(nullValue()));
        }

        @Test
        @DisplayName("scope=all: 내 영역이 열람 Y 면 맡은 과정의 모든 영역, N 이면 area 와 같음")
        void scopeAll() throws Exception {
            my(USER02).andExpect(jsonPath("$.items[*].templateKey", contains("T2", "TN")));
            my(USER02, "scope", "all").andExpect(jsonPath("$.total").value(4));
            my(USER01, "scope", "all").andExpect(jsonPath("$.total").value(3));
            my(USER01, "scope", "everything").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("담당자가 없는 영역의 할 일은 담당자가 배정되면 그 사람 목록에 나타남 (20번)")
        void assignedLater() throws Exception {
            jdbc.sql("DELETE FROM course_area_manager WHERE course_id = 1 AND area_id = 2").update();
            my(USER02).andExpect(jsonPath("$.total").value(0));
            jdbc.sql("INSERT INTO course_area_manager (course_id, area_id, email, user_id) VALUES (1, 2, 'user02@example.com', 5)")
                    .update();
            my(USER02).andExpect(jsonPath("$.items[*].templateKey", contains("T2", "TN")));
        }

        @Test
        @DisplayName("status 필터 (쉼표로 여러 개), date 로 상태 기준일 변경")
        void statusAndDate() throws Exception {
            my(USER01, "status", "OVERDUE")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1")));
            my(USER01, "status", "OVERDUE,ALWAYS")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1", "TA")));
            // 10-30(금) 기준이면 11-02(월) 마감은 1영업일 → 임박
            my(USER01, "date", "2026-10-30", "status", "DUE_SOON")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1")));
            my(USER01, "status", "LATE")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }

        @Test
        @DisplayName("완료 여부·확인 대기: 완료하면 done=true 와 AWAITING_REVIEW 로 찾는다")
        void done() throws Exception {
            completedByUser01(taskId(COURSE_1, T_REVIEW));
            my(USER01, "done", "true")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1")))
                    .andExpect(jsonPath("$.items[0].status").value("AWAITING_REVIEW"))
                    .andExpect(jsonPath("$.items[0].isDone").value(true));
            my(USER01, "done", "false").andExpect(jsonPath("$.items[*].templateKey", contains("TN", "TA")));
            my(USER01, "status", "AWAITING_REVIEW").andExpect(jsonPath("$.total").value(1));
        }

        @Test
        @DisplayName("마감일 범위·검색·단계·과정·사업 필터")
        void filters() throws Exception {
            my(USER01, "from", "2026-12-01").andExpect(jsonPath("$.items[*].templateKey", contains("TN")));
            my(USER01, "to", "2026-11-30").andExpect(jsonPath("$.items[*].templateKey", contains("T1")));
            my(USER01, "q", "공통").andExpect(jsonPath("$.items[*].templateKey", contains("TN")));
            my(USER01, "stage", "상시").andExpect(jsonPath("$.items[*].templateKey", contains("TA")));
            my(USER01, "courseId", String.valueOf(COURSE_CLOSED)).andExpect(jsonPath("$.total").value(0));
            my(USER01, "business", "사업 1").andExpect(jsonPath("$.total").value(3));
            my(USER01, "business", "없는 사업").andExpect(jsonPath("$.total").value(0));
            my(USER01, "from", "2026-12-01", "to", "2026-11-01").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("정렬·페이지")
        void sortAndPage() throws Exception {
            my(USER01, "sort", "dueDate,desc")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("TN", "T1", "TA")));
            my(USER01, "sort", "name,asc")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("TN", "T1", "TA")));   // 공통 < 확인, 상시는 맨 뒤
            my(USER01, "size", "2", "page", "2")
                    .andExpect(jsonPath("$.total").value(3))
                    .andExpect(jsonPath("$.items[*].templateKey", contains("TA")));
            my(USER01, "sort", "id,asc").andExpect(status().isBadRequest());
            my(USER01, "size", "101").andExpect(status().isBadRequest());
            my(USER01, "page", "0").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("로그인하지 않으면 401")
        void requiresLogin() throws Exception {
            mvc.perform(get("/api/tasks/my")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("할 일 목록 GET /api/tasks (리더·관리자, 10·16·17번)")
    class LeaderList {

        private ResultActions list(String as, String... params) throws Exception {
            var request = get("/api/tasks").cookie(loginAs(as));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mvc.perform(request);
        }

        @Test
        @DisplayName("조직 단위 리더: 자기 조직 과정 + 폐쇄된 조직 과정")
        void orgLeader() throws Exception {
            list(ORG_LEADER, "scope", "leader")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(8))
                    .andExpect(jsonPath("$.items[*].courseKey", everyItem(is(oneOf("C-1", "C-CLOSED")))));
            list(OTHER_ORG_LEADER, "scope", "leader")
                    .andExpect(jsonPath("$.total").value(8))
                    .andExpect(jsonPath("$.items[*].courseKey", everyItem(is(oneOf("C-ORG2", "C-CLOSED")))));
        }

        @Test
        @DisplayName("영역 리더: 모든 조직의 자기 영역 + 같은 조직의 다른 영역(보기만) + 폐쇄된 조직")
        void areaLeader() throws Exception {
            list(OTHER_AREA_LEADER, "scope", "leader", "courseId", String.valueOf(COURSE_1))
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T2")));
            list(OTHER_AREA_LEADER, "scope", "leader", "courseId", String.valueOf(COURSE_ORG2))
                    .andExpect(jsonPath("$.total").value(4));                       // 내 소속 조직: 다른 영역도 보기만
            list(OTHER_AREA_LEADER, "scope", "leader", "courseId", String.valueOf(COURSE_CLOSED))
                    .andExpect(jsonPath("$.total").value(4));
            list(OTHER_AREA_LEADER, "scope", "leader").andExpect(jsonPath("$.total").value(9));
        }

        @Test
        @DisplayName("관리자: leader·all 모두 전체")
        void admin() throws Exception {
            list(ADMIN, "scope", "all").andExpect(jsonPath("$.total").value(12));
            list(ADMIN, "scope", "leader").andExpect(jsonPath("$.total").value(12));
        }

        @Test
        @DisplayName("리더 확인 대기: scope=leader&status=AWAITING_REVIEW")
        void awaitingReview() throws Exception {
            completedByUser01(taskId(COURSE_1, T_REVIEW));
            list(ORG_LEADER, "scope", "leader", "status", "AWAITING_REVIEW")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1")))
                    .andExpect(jsonPath("$.items[0].isDone").value(true));
            list(OTHER_AREA_LEADER, "scope", "leader", "status", "AWAITING_REVIEW")
                    .andExpect(jsonPath("$.total").value(0));
        }

        @Test
        @DisplayName("canConfirm: 확인 대기 중 확인 권한이 있는 건만 true. 영역 리더가 보기만 하는 건은 false (16번)")
        void canConfirm() throws Exception {
            action(ADMIN, taskId(COURSE_ORG2, T_REVIEW), "complete", null).andExpect(status().isOk());
            list(OTHER_ORG_LEADER, "scope", "leader", "status", "AWAITING_REVIEW")
                    .andExpect(jsonPath("$.items[*].courseKey", contains("C-ORG2")))
                    .andExpect(jsonPath("$.items[0].canConfirm").value(true));
            list(OTHER_AREA_LEADER, "scope", "leader", "status", "AWAITING_REVIEW")      // 조직 2 의 영역 1 → 보기만
                    .andExpect(jsonPath("$.items[*].courseKey", contains("C-ORG2")))
                    .andExpect(jsonPath("$.items[0].canConfirm").value(false));
            list(ADMIN, "scope", "all", "status", "AWAITING_REVIEW")
                    .andExpect(jsonPath("$.items[0].canConfirm").value(true));
            list(OTHER_ORG_LEADER, "scope", "leader", "done", "false")                  // 미완료는 확인 대상 아님
                    .andExpect(jsonPath("$.items[*].canConfirm", everyItem(is(false))));

            completedByUser01(taskId(COURSE_1, T_REVIEW));
            mvc.perform(get("/api/tasks/my").cookie(loginAs(USER01)).param("status", "AWAITING_REVIEW"))
                    .andExpect(jsonPath("$.items[0].canConfirm").value(false));       // 담당자는 확인 불가
        }

        @Test
        @DisplayName("담당자 403, 리더의 scope=all 403, scope 없거나 잘못되면 400")
        void forbidden() throws Exception {
            list(USER01, "scope", "leader")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                    .andExpect(jsonPath("$.error.message").value("해당 범위를 조회할 권한이 없습니다."));
            list(ORG_LEADER, "scope", "all")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            list(ORG_LEADER).andExpect(status().isBadRequest());
            list(ORG_LEADER, "scope", "mine").andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("담당자 홈 GET /api/home/assignee")
    class AssigneeHome {

        private ResultActions home(String as, String... params) throws Exception {
            var request = get("/api/home/assignee").cookie(loginAs(as));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mvc.perform(request);
        }

        @Test
        @DisplayName("숫자·이번 달·지난 마감·다음 할 일·이번 주 (상시 업무와 폐쇄된 조직 과정은 빠짐)")
        void summary() throws Exception {
            home(USER01)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.asOf").value("2026-11-09"))
                    .andExpect(jsonPath("$.counts.overdue").value(1))            // T1 (11-02)
                    .andExpect(jsonPath("$.counts.dueSoon").value(0))
                    .andExpect(jsonPath("$.counts.awaitingReview").value(0))
                    .andExpect(jsonPath("$.counts.courses").value(1))            // 폐쇄된 조직 과정 제외
                    .andExpect(jsonPath("$.month.due").value(1))
                    .andExpect(jsonPath("$.month.done").value(0))
                    .andExpect(jsonPath("$.past.due").value(1))
                    .andExpect(jsonPath("$.past.done").value(0))
                    .andExpect(jsonPath("$.nextTask.templateKey").value("TN"))   // 기한 지난 T1 이 아니라 오늘 이후 첫 건
                    .andExpect(jsonPath("$.nextTask.dueDate").value("2026-12-31"))
                    .andExpect(jsonPath("$.week[*].date", contains(
                            "2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13")))
                    .andExpect(jsonPath("$.week[*].count", everyItem(is(0))))
                    .andExpect(jsonPath("$.week[0].nonWorkingReason").value(nullValue()));
        }

        @Test
        @DisplayName("완료하면 기한 지남에서 빠지고 확인 대기·처리율에 들어감")
        void completed() throws Exception {
            completedByUser01(taskId(COURSE_1, T_REVIEW));
            home(USER01)
                    .andExpect(jsonPath("$.counts.overdue").value(0))
                    .andExpect(jsonPath("$.counts.awaitingReview").value(1))
                    .andExpect(jsonPath("$.month.done").value(1))
                    .andExpect(jsonPath("$.past.due").value(1))
                    .andExpect(jsonPath("$.past.done").value(1));
        }

        @Test
        @DisplayName("이번 주: 그날 마감 수, 기한 지난 미완료, 공휴일 이름. 주중(목)이면 그 주 월요일부터")
        void week() throws Exception {
            jdbc.sql("UPDATE task SET due_date = '2026-11-10' WHERE id = :id")
                    .param("id", taskId(COURSE_1, T_NO_AREA)).update();
            jdbc.sql("UPDATE task SET due_date = '2026-11-11', status = 'DONE' WHERE id = :id")
                    .param("id", taskId(COURSE_1, T_REVIEW)).update();
            jdbc.sql("INSERT INTO holiday (holiday_date, name, source) VALUES ('2026-11-13', '테스트 휴무일', 'MANUAL')")
                    .update();
            clock.set(Instant.parse("2026-11-12T00:00:00Z"));                   // 목요일

            home(USER01)
                    .andExpect(jsonPath("$.asOf").value("2026-11-12"))
                    .andExpect(jsonPath("$.week[0].date").value("2026-11-09"))
                    .andExpect(jsonPath("$.week[*].count", contains(0, 1, 1, 0, 0)))
                    .andExpect(jsonPath("$.week[*].hasOverdue", contains(false, true, false, false, false)))
                    .andExpect(jsonPath("$.week[4].nonWorkingReason").value("테스트 휴무일"))
                    .andExpect(jsonPath("$.counts.overdue").value(1))
                    .andExpect(jsonPath("$.past.due").value(2))
                    .andExpect(jsonPath("$.past.done").value(1))
                    .andExpect(jsonPath("$.nextTask").value(nullValue()));          // 오늘 이후 미완료 없음
        }

        @Test
        @DisplayName("사업 필터: 없는 사업이면 모두 0")
        void business() throws Exception {
            home(USER01, "business", "사업 1").andExpect(jsonPath("$.counts.overdue").value(1));
            home(USER01, "business", "없는 사업")
                    .andExpect(jsonPath("$.counts.overdue").value(0))
                    .andExpect(jsonPath("$.counts.courses").value(0))
                    .andExpect(jsonPath("$.past.due").value(0))
                    .andExpect(jsonPath("$.nextTask").value(nullValue()));
        }

        @Test
        @DisplayName("로그인하지 않으면 401")
        void requiresLogin() throws Exception {
            mvc.perform(get("/api/home/assignee")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("리더 홈 GET /api/home/leader, /feed (10·16·17번)")
    class LeaderHome {

        private ResultActions home(String as, String... params) throws Exception {
            var request = get("/api/home/leader").cookie(loginAs(as));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mvc.perform(request);
        }

        private ResultActions feed(String as, String... params) throws Exception {
            var request = get("/api/home/leader/feed").cookie(loginAs(as));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mvc.perform(request);
        }

        @Test
        @DisplayName("범위 이름·폐쇄된 조직·기한 지남 추이(6주, 오래된 주부터)·과정 진행률")
        void summary() throws Exception {
            home(ORG_LEADER)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.scopes[*].scopeType", contains("ORG_UNIT")))
                    .andExpect(jsonPath("$.scopes[0].scopeValue").value("조직 단위 1"))
                    .andExpect(jsonPath("$.publicOrgUnits", contains("조직 단위 3 (폐쇄)")))
                    .andExpect(jsonPath("$.awaitingReview").value(0))
                    .andExpect(jsonPath("$.overdueTrend[*].weekStart", contains(
                            "2026-10-05", "2026-10-12", "2026-10-19", "2026-10-26", "2026-11-02", "2026-11-09")))
                    .andExpect(jsonPath("$.overdueTrend[4].weekEnd").value("2026-11-08"))
                    .andExpect(jsonPath("$.overdueTrend[*].count", contains(0, 0, 0, 0, 2, 0)))   // 과정 1·폐쇄 과정의 T1
                    .andExpect(jsonPath("$.courseProgress[*].courseId", contains(1, 2)))       // 내 조직 + 폐쇄된 조직
                    .andExpect(jsonPath("$.courseProgress[0].name").value("과정 1"))
                    .andExpect(jsonPath("$.courseProgress[0].progress").value(0))
                    .andExpect(jsonPath("$.feed", empty()));
            home(OTHER_AREA_LEADER).andExpect(jsonPath("$.scopes[0].scopeType").value("AREA"))
                    .andExpect(jsonPath("$.scopes[0].scopeValue").value("영역 2"));
            home(ADMIN).andExpect(jsonPath("$.scopes[0].scopeType").value("ALL"))
                    .andExpect(jsonPath("$.scopes[0].scopeValue").value(nullValue()))
                    .andExpect(jsonPath("$.courseProgress[*].courseId", contains(1, 2, 3)));
        }

        @Test
        @DisplayName("완료하면 확인 대기·진행률·피드에 반영. 늦게 완료한 건은 추이에 남고 제때 완료한 건은 빠짐")
        void afterComplete() throws Exception {
            long t1 = taskId(COURSE_1, T_REVIEW);
            completedByUser01(t1);                                                   // 11-05 완료 (마감 11-02)
            home(ORG_LEADER)
                    .andExpect(jsonPath("$.awaitingReview").value(1))
                    .andExpect(jsonPath("$.overdueTrend[4].count").value(2))
                    .andExpect(jsonPath("$.courseProgress[0].progress").value(100))       // 마감 지난 1건 중 1건 (과정 목록과 같은 기준)
                    .andExpect(jsonPath("$.feed[0].action").value("COMPLETE"))
                    .andExpect(jsonPath("$.feed[0].at").value("2026-11-05T10:00:00+09:00"))
                    .andExpect(jsonPath("$.feed[0].actor.email").value(USER01))
                    .andExpect(jsonPath("$.feed[0].actorRole").value("ASSIGNEE"))
                    .andExpect(jsonPath("$.feed[0].onBehalfOf").value(nullValue()))
                    .andExpect(jsonPath("$.feed[0].memo").value("자료 첨부함"))
                    .andExpect(jsonPath("$.feed[0].task.id").value(t1))
                    .andExpect(jsonPath("$.feed[0].task.name").value("확인 필요 할 일"))
                    .andExpect(jsonPath("$.feed[0].task.courseName").value("과정 1"));

            mvc.perform(get("/api/courses/1").cookie(loginAs(ORG_LEADER)))
                    .andExpect(jsonPath("$.progress").value(100));                         // 과정 상세와 같은 값
            jdbc.sql("UPDATE task SET completed_at = '2026-11-01T01:00:00Z' WHERE id = :id").param("id", t1).update();
            home(ORG_LEADER).andExpect(jsonPath("$.overdueTrend[4].count").value(1));
        }

        @Test
        @DisplayName("피드는 리더 범위 안 기록만, 최신순·페이지")
        void feedScopeAndPage() throws Exception {
            long t1 = taskId(COURSE_1, T_REVIEW);
            completedByUser01(t1);
            action(ORG_LEADER, t1, "review", null).andExpect(status().isOk());

            feed(ORG_LEADER)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.size").value(12))
                    .andExpect(jsonPath("$.items[*].action", contains("REVIEW", "COMPLETE")))
                    .andExpect(jsonPath("$.items[0].memo").value(""));
            feed(ORG_LEADER, "size", "1", "page", "2")
                    .andExpect(jsonPath("$.items[*].action", contains("COMPLETE")));
            feed(OTHER_AREA_LEADER).andExpect(jsonPath("$.total").value(0));       // 조직 1 의 영역 1 → 범위 밖
            feed(ORG_LEADER, "size", "0").andExpect(status().isBadRequest());
            feed(ORG_LEADER, "page", "0").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("사업 필터: 없는 사업이면 비어 있음")
        void business() throws Exception {
            completedByUser01(taskId(COURSE_1, T_REVIEW));
            home(ORG_LEADER, "business", "없는 사업")
                    .andExpect(jsonPath("$.awaitingReview").value(0))
                    .andExpect(jsonPath("$.overdueTrend[*].count", everyItem(is(0))))
                    .andExpect(jsonPath("$.courseProgress", empty()))
                    .andExpect(jsonPath("$.feed", empty()));
        }

        @Test
        @DisplayName("담당자는 403")
        void forbidden() throws Exception {
            home(USER01).andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            feed(USER01).andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("과정 조회 GET /api/courses, /{id}, /{id}/tasks, /{id}/changes (03-courses.md, 10·16·17번)")
    class CourseRead {

        private ResultActions call(String as, String path, String... params) throws Exception {
            var request = get(path).cookie(loginAs(as));
            for (int i = 0; i < params.length; i += 2) {
                request.param(params[i], params[i + 1]);
            }
            return mvc.perform(request);
        }

        @Test
        @DisplayName("과정 목록: 역할별 볼 수 있는 과정 (담당자에게 폐쇄된 조직 과정은 안 보임)")
        void listScope() throws Exception {
            call(USER01, "/api/courses", "sort", "id,asc")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].id", contains(1)));
            call(ORG_LEADER, "/api/courses", "sort", "id,asc")
                    .andExpect(jsonPath("$.items[*].id", contains(1, 2)));                // 내 조직 + 폐쇄된 조직
            call(OTHER_AREA_LEADER, "/api/courses", "sort", "id,asc")
                    .andExpect(jsonPath("$.items[*].id", contains(1, 2, 3)));             // 영역 2 할 일이 있는 과정 + 내 조직
            call(OTHER_ORG_LEADER, "/api/courses", "sort", "id,asc")
                    .andExpect(jsonPath("$.items[*].id", contains(2, 3)));
            call(ADMIN, "/api/courses").andExpect(jsonPath("$.total").value(3));
        }

        @Test
        @DisplayName("과정 목록 필터·검증, 보관된 과정은 빠짐")
        void listFilters() throws Exception {
            call(ADMIN, "/api/courses", "orgUnit", "조직 단위 2").andExpect(jsonPath("$.items[*].id", contains(3)));
            call(ADMIN, "/api/courses", "q", "폐쇄").andExpect(jsonPath("$.items[*].id", contains(2)));
            call(ADMIN, "/api/courses", "status", "ENDED").andExpect(jsonPath("$.total").value(0));
            call(ADMIN, "/api/courses", "business", "없는 사업").andExpect(jsonPath("$.total").value(0));
            call(ADMIN, "/api/courses", "sort", "name,asc")
                    .andExpect(jsonPath("$.items[*].id", contains(1, 3, 2)));             // 과정 1 < 조직 2 과정 < 폐쇄 과정
            call(ADMIN, "/api/courses").andExpect(jsonPath("$.items[*].id", contains(3, 2, 1)));  // 기본 startDate,desc
            call(ADMIN, "/api/courses", "sort", "capacity,asc").andExpect(status().isBadRequest());
            call(ADMIN, "/api/courses", "size", "101").andExpect(status().isBadRequest());
            jdbc.sql("UPDATE course SET deleted_at = now() WHERE id = 1").update();
            call(ADMIN, "/api/courses").andExpect(jsonPath("$.total").value(2));
            call(ADMIN, "/api/courses/1").andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.message").value("과정을 찾을 수 없습니다."));
        }

        @Test
        @DisplayName("과정 상세: 정보·영역별 담당자")
        void detail() throws Exception {
            call(USER01, "/api/courses/1")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.externalKey").value("C-1"))
                    .andExpect(jsonPath("$.business").value("사업 1"))
                    .andExpect(jsonPath("$.orgUnit").value("조직 단위 1"))
                    .andExpect(jsonPath("$.status").value("ONGOING"))
                    .andExpect(jsonPath("$.assignees['영역 1'][0].email").value(USER01))
                    .andExpect(jsonPath("$.assignees['영역 2'][0].email").value(USER02));
            call(USER01, "/api/courses/999").andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("P01 조직 단위 1 리더가 조직 단위 2 과정의 요약·할 일 → 거부 (폐쇄된 조직이면 허용)")
        void p01() throws Exception {
            call(ORG_LEADER, "/api/courses/" + COURSE_ORG2)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"))
                    .andExpect(jsonPath("$.error.message").value("담당 범위 밖의 과정입니다."));
            call(ORG_LEADER, "/api/courses/" + COURSE_ORG2 + "/tasks").andExpect(status().isForbidden());
            call(ORG_LEADER, "/api/courses/" + COURSE_ORG2 + "/changes").andExpect(status().isForbidden());
            call(ORG_LEADER, "/api/courses/" + COURSE_CLOSED).andExpect(status().isOk());
            call(ORG_LEADER, "/api/courses/" + COURSE_CLOSED + "/tasks").andExpect(jsonPath("$.total").value(4));
        }

        @Test
        @DisplayName("17번: 담당자는 맡은 과정이라도 폐쇄된 조직이면 403")
        void closedOrgForAssignee() throws Exception {
            call(USER01, "/api/courses/" + COURSE_CLOSED).andExpect(status().isForbidden());
            call(USER01, "/api/courses/" + COURSE_CLOSED + "/tasks").andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("과정별 할 일: 담당자는 내 영역(열람 허용이면 전체), 영역 리더는 다른 조직이면 자기 영역만")
        void tasks() throws Exception {
            call(USER01, "/api/courses/1/tasks")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.size").value(100))
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1", "TN", "TA")));   // 영역 1 은 열람 N
            call(USER02, "/api/courses/1/tasks").andExpect(jsonPath("$.total").value(4));        // 영역 2 는 열람 Y
            call(OTHER_AREA_LEADER, "/api/courses/1/tasks")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T2")));             // 다른 조직 → 영역 2 만
            call(OTHER_AREA_LEADER, "/api/courses/3/tasks").andExpect(jsonPath("$.total").value(4)); // 내 조직 → 보기만 포함
            call(USER01, "/api/courses/1/tasks", "stage", "상시")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("TA")));
            call(USER01, "/api/courses/1/tasks", "status", "OVERDUE")
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T1")));
        }

        @Test
        @DisplayName("일정 변경 이력: 바뀐 값만, 바꾼 사람, 재계산·유지 건수, 최신순")
        void changes() throws Exception {
            jdbc.sql("""
                    INSERT INTO course_schedule_history (course_id, old_start_date, old_end_date, new_start_date,
                                                         new_end_date, source, kept_done_task_count,
                                                         recalculated_task_count, changed_by, changed_at) VALUES
                        (1, '2026-10-26', '2026-12-31', '2026-11-02', '2026-12-31', 'MANUAL', 0, 3, 1, '2026-11-01T01:00:00Z'),
                        (1, '2026-11-02', '2026-12-31', '2026-11-02', '2027-01-15', 'IMPORT', 1, 2, NULL, '2026-11-05T01:00:00Z');
                    """).update();
            call(USER01, "/api/courses/1/changes")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2))
                    .andExpect(jsonPath("$.items[0].at").value("2026-11-05T10:00:00+09:00"))
                    .andExpect(jsonPath("$.items[0].actor").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].changes[*].field", contains("endDate")))
                    .andExpect(jsonPath("$.items[0].changes[0].before").value("2026-12-31"))
                    .andExpect(jsonPath("$.items[0].changes[0].after").value("2027-01-15"))
                    .andExpect(jsonPath("$.items[0].recalculatedTasks").value(2))
                    .andExpect(jsonPath("$.items[0].keptDoneTasks").value(1))
                    .andExpect(jsonPath("$.items[1].actor.email").value(ADMIN))
                    .andExpect(jsonPath("$.items[1].changes[*].field", contains("startDate")));
            call(USER01, "/api/courses/1/changes", "size", "1", "page", "2")
                    .andExpect(jsonPath("$.items[0].recalculatedTasks").value(3));
        }
    }

    @Nested
    @DisplayName("공통 업무 맡기 claim · claim/cancel · PUT owner (운영 측 답변 11/16)")
    class CommonTaskOwner {

        private ResultActions assign(String as, long taskId, String body) throws Exception {
            return mvc.perform(put("/api/tasks/{id}/owner", taskId).cookie(loginAs(as)).with(xsrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body));
        }

        private Long owner(long taskId) {
            return jdbc.sql("SELECT owner_id FROM task WHERE id = :id").param("id", taskId)
                    .query((rs, n) -> rs.getObject("owner_id", Long.class)).list().getFirst();   // NULL 이면 null
        }

        private int ownerAudits(long taskId) {
            return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'TASK_OWNER_CHANGE' AND target_id = :id")
                    .param("id", taskId).query(Integer.class).single();
        }

        @Test
        @DisplayName("맡기 전에는 과정 담당자 모두, 맡으면 그 사람만 담당자로서 완료하고 다른 담당자는 보기만")
        void claimMakesOnlyOwnerAssignee() throws Exception {
            long id = taskId(COURSE_1, T_NO_AREA);
            detail(USER02, id)
                    .andExpect(jsonPath("$.owner").value(nullValue()))
                    .andExpect(jsonPath("$.permissions.canComplete").value(true))
                    .andExpect(jsonPath("$.permissions.canClaim").value(true))
                    .andExpect(jsonPath("$.permissions.canReleaseClaim").value(false))
                    .andExpect(jsonPath("$.permissions.canAssignOwner").value(false));

            action(USER01, id, "claim", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.owner.email").value(USER01))
                    .andExpect(jsonPath("$.owner.name").value("담당자 1"))
                    .andExpect(jsonPath("$.assignees[*].email", contains(USER01, USER02)))   // 맡을 수 있는 사람
                    .andExpect(jsonPath("$.permissions.canClaim").value(false))
                    .andExpect(jsonPath("$.permissions.canReleaseClaim").value(true));
            action(USER01, id, "claim", null).andExpect(status().isOk());   // 다시 눌러도 그대로
            assertThat(ownerAudits(id)).isEqualTo(1);

            detail(USER02, id)
                    .andExpect(jsonPath("$.owner.email").value(USER01))
                    .andExpect(jsonPath("$.permissions.canComplete").value(false))
                    .andExpect(jsonPath("$.permissions.canClaim").value(false))
                    .andExpect(jsonPath("$.permissions.canReleaseClaim").value(false));
            action(USER02, id, "claim", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALREADY_CLAIMED"));
            action(USER02, id, "complete", null).andExpect(status().isForbidden());
            action(USER02, id, "claim/cancel", null).andExpect(status().isForbidden());
            mvc.perform(get("/api/tasks/my").cookie(loginAs(USER02)))
                    .andExpect(jsonPath("$.items[*].templateKey", contains("T2")));
            mvc.perform(get("/api/tasks/my").cookie(loginAs(USER01)))
                    .andExpect(jsonPath("$.items[?(@.templateKey == 'TN')].owner.email", contains(USER01)));

            action(USER01, id, "complete", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ASSIGNEE"));
            action(USER01, id, "claim/cancel", null)   // 완료 뒤에는 맡기 대상 아님
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_ALREADY_DONE"));
        }

        @Test
        @DisplayName("맡기 취소는 본인·확인 범위 리더, 지정은 확인 범위 리더·관리자. 리더가 대신 완료하면 맡은 사람이 원 담당자")
        void releaseAndAssign() throws Exception {
            long id = taskId(COURSE_1, T_NO_AREA);
            action(USER01, id, "claim", null).andExpect(status().isOk());
            action(USER01, id, "claim/cancel", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.owner").value(nullValue()));
            action(USER01, id, "claim/cancel", null).andExpect(status().isOk());   // 이미 비었으면 그대로

            detail(ORG_LEADER, id).andExpect(jsonPath("$.permissions.canAssignOwner").value(true));
            assign(USER01, id, "{\"email\":\"" + USER02 + "\"}").andExpect(status().isForbidden());   // 담당자는 지정 불가
            assign(ORG_LEADER, id, "{\"email\":\"" + USER02.toUpperCase() + "\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.owner.email").value(USER02));
            assertThat(owner(id)).isEqualTo(5L);
            String changes = jdbc.sql("""
                            SELECT changes::text FROM audit_log WHERE action = 'TASK_OWNER_CHANGE' AND target_id = :id
                             ORDER BY id DESC LIMIT 1""")
                    .param("id", id).query(String.class).single();
            assertThat(changes).contains("\"via\": \"ASSIGN\"", "\"after\": 5", "\"before\": null");

            action(ORG_LEADER, id, "complete", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logs[0].actorRole").value("LEADER"))
                    .andExpect(jsonPath("$.logs[0].onBehalfOf.email").value(USER02));
            action(ADMIN, id, "cancel", null).andExpect(status().isOk());
            assertThat(owner(id)).isEqualTo(5L);   // 완료 취소해도 맡은 사람은 그대로

            assign(ADMIN, id, "{\"email\":null}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.owner").value(nullValue()));
        }

        @Test
        @DisplayName("영역 있는 할 일 409 TASK_NOT_COMMON, 과정 담당자가 아니면 422 OWNER_NOT_ASSIGNEE, 범위 밖 리더 403")
        void rejects() throws Exception {
            long id = taskId(COURSE_1, T_NO_AREA);
            action(USER01, taskId(COURSE_1, T_REVIEW), "claim", null)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_COMMON"));
            assign(ADMIN, id, "{\"email\":\"" + ORG_LEADER + "\"}")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("OWNER_NOT_ASSIGNEE"));
            assign(OTHER_ORG_LEADER, id, "{\"email\":\"" + USER01 + "\"}").andExpect(status().isForbidden());
            action(ORG_LEADER, id, "claim", null).andExpect(status().isForbidden());   // 과정 담당자가 아닌 리더는 지정으로
            assertThat(owner(id)).isNull();
            assertThat(ownerAudits(id)).isZero();
        }

        @Test
        @DisplayName("과정 담당에서 빠지면 맡고 있던 공통 업무는 다시 과정 담당자 모두의 일")
        void removedAssigneeReleases() throws Exception {
            long id = taskId(COURSE_1, T_NO_AREA);
            action(USER02, id, "claim", null).andExpect(status().isOk());
            mvc.perform(patch("/api/admin/courses/{id}", COURSE_1).cookie(loginAs(ADMIN)).with(xsrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"assignees\":{\"영역 2\":[]}}"))
                    .andExpect(status().isOk());
            assertThat(owner(id)).isNull();
            detail(USER01, id).andExpect(jsonPath("$.permissions.canComplete").value(true));
        }
    }

    @Nested
    @DisplayName("상시 업무 메모 POST /api/tasks/{id}/memo (24번)")
    class Memo {

        @Test
        @DisplayName("담당자 메모: 상태는 그대로(ALWAYS), MEMO 기록이 쌓인다")
        void byAssignee() throws Exception {
            long id = taskId(COURSE_1, T_ALWAYS);
            action(USER01, id, "memo", "{\"memo\":\"  11/3 주간 공지 확인함 \"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ALWAYS"))
                    .andExpect(jsonPath("$.isDone").value(false))
                    .andExpect(jsonPath("$.logs[0].action").value("MEMO"))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("ASSIGNEE"))
                    .andExpect(jsonPath("$.logs[0].memo").value("11/3 주간 공지 확인함"));
            action(ORG_LEADER, id, "memo", "{\"memo\":\"리더 확인\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.logs[*].action", contains("MEMO", "MEMO")))
                    .andExpect(jsonPath("$.logs[0].actorRole").value("LEADER"));

            assertThat(jdbc.sql("SELECT status FROM task WHERE id = :id").param("id", id).query(String.class).single())
                    .isEqualTo("TODO");
        }

        @Test
        @DisplayName("상시 업무가 아니면 409 TASK_NOT_ALWAYS")
        void notAlways() throws Exception {
            action(USER01, taskId(COURSE_1, T_REVIEW), "memo", "{\"memo\":\"메모\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("TASK_NOT_ALWAYS"))
                    .andExpect(jsonPath("$.error.message").value("상시 업무에만 메모를 남길 수 있습니다."));
        }

        @Test
        @DisplayName("다른 영역 상시 업무는 보기만 되는 담당자도 메모 불가 → 403 (운영 측 추가 답변)")
        void otherArea() throws Exception {
            action(USER02, taskId(COURSE_1, T_ALWAYS), "memo", "{\"memo\":\"메모\"}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));
        }

        @Test
        @DisplayName("빈 메모 → 400 VALIDATION_FAILED")
        void blank() throws Exception {
            long id = taskId(COURSE_1, T_ALWAYS);
            action(USER01, id, "memo", "{\"memo\":\"  \"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            action(USER01, id, "memo", "{}").andExpect(status().isBadRequest());
            assertThat(logCount(id)).isZero();
        }
    }

    /** 운영 측 공통 테스트 세트 P01·P02 를 API 로 (거부 = 403, CLAUDE.md 임시안) */
    @Nested
    @DisplayName("공통 테스트 P01·P02")
    class CommonSet {

        @Test
        @DisplayName("P01 조직 단위 1 리더가 조직 단위 2 과정의 할 일·확인 API 호출 → 거부 (폐쇄된 조직은 허용)")
        void p01() throws Exception {
            long id = taskId(COURSE_ORG2, T_REVIEW);
            completedByUser01(id);

            detail(ORG_LEADER, id).andExpect(status().isForbidden());
            action(ORG_LEADER, id, "review", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));
            action(ORG_LEADER, taskId(COURSE_ORG2, T_AREA2), "complete", "{}").andExpect(status().isForbidden());

            long closed = taskId(COURSE_CLOSED, T_REVIEW);
            completedByUser01(closed);
            action(ORG_LEADER, closed, "review", null).andExpect(status().isOk());
        }

        @Test
        @DisplayName("P02 영역 2 리더가 영역 1 할 일을 확인 처리 → 거부 (같은 조직이면 보기만)")
        void p02() throws Exception {
            long sameOrg = taskId(COURSE_ORG2, T_REVIEW);    // 조직 2 과정의 영역 1
            completedByUser01(sameOrg);
            detail(OTHER_AREA_LEADER, sameOrg)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.permissions.canConfirm").value(false));
            action(OTHER_AREA_LEADER, sameOrg, "review", null)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("OUT_OF_SCOPE"));

            long otherOrg = taskId(COURSE_1, T_REVIEW);       // 조직 1 과정의 영역 1
            completedByUser01(otherOrg);
            action(OTHER_AREA_LEADER, otherOrg, "review", null).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("없는 할 일·없어진 할 일(OBSOLETE)은 404")
    void notFound() throws Exception {
        detail(ADMIN, 99_999)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.error.message").value("할 일을 찾을 수 없습니다."));

        long id = taskId(COURSE_1, T_AREA2);
        jdbc.sql("UPDATE task SET status = 'OBSOLETE' WHERE id = :id").param("id", id).update();
        detail(ADMIN, id).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("보관된 과정의 할 일은 404")
    void archivedCourse() throws Exception {
        long id = taskId(COURSE_1, T_REVIEW);
        jdbc.sql("UPDATE course SET deleted_at = now() WHERE id = :id").param("id", COURSE_1).update();
        detail(ADMIN, id).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/tasks/{id}", taskId(COURSE_1, T_REVIEW))).andExpect(status().isUnauthorized());
    }

}
