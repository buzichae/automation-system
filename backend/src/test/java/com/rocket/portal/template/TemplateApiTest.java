package com.rocket.portal.template;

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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 할 일 템플릿 API (05-admin-courses.md) 와 템플릿 변경 → 할 일 다시 맞추기 (질의응답 23번).
 * 오늘은 2026-11-09(월) KST 로 고정. 공휴일은 넣지 않는다 (주말만 당김).
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + TemplateApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TemplateApiTest.ClockOverride.class})
class TemplateApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");

    // setUp 의 INSERT 순서대로 ID 가 1부터
    private static final long TEMPLATE_1 = 1;
    private static final long RUNNING = 1, ENDED = 2, DELETED = 3, OTHER_BUSINESS = 4;
    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com";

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
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1);
                INSERT INTO area (code, name, sort_order) VALUES ('area1', '영역 1', 1), ('area2', '영역 2', 2);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1);
                INSERT INTO business (name) VALUES ('사업 1'), ('사업 2');
                INSERT INTO course (business_id, external_key, name, start_date, end_date, length_type, org_unit_id, deleted_at)
                    VALUES (1, 'C-1', '진행 중 과정', '2026-11-02', '2026-12-31', 'SHORT', 1, NULL),
                           (1, 'C-2', '끝난 과정', '2026-09-01', '2026-10-30', 'SHORT', 1, NULL),
                           (1, 'C-3', '보관된 과정', '2026-11-02', '2026-12-31', 'SHORT', 1, now()),
                           (2, 'C-4', '다른 사업 과정', '2026-11-02', '2026-12-31', 'SHORT', 1, NULL);
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, tags, base_date_type,
                                           requires_leader_check, sort_order)
                    VALUES (1, 'T1', '할 일 1', '운영', 1, '["태그 1"]', 'START_DATE', true, 1);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days)
                    VALUES (1, 'DEFAULT', '', 7);
                """).update();
        for (long course : new long[]{RUNNING, ENDED, OTHER_BUSINESS}) {
            taskGeneration.generateForNewCourse(course);
        }
        // 끝난 과정의 할 일은 완료 처리됨
        jdbc.sql("UPDATE task SET status = 'DONE', completed_by = 1, completed_at = now() WHERE course_id = :c")
                .param("c", ENDED).update();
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

    private ResultActions patchTemplate(String as, long id, String body) throws Exception {
        return mvc.perform(patch("/api/admin/templates/{id}", id).cookie(loginAs(as)).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static final String NEW_TEMPLATE = """
            {"business":"사업 1","templateKey":"T2","name":"할 일 2","stage":"준비","area":"영역 2",
             "tags":["태그 2"],"baseDate":"END_DATE","offsets":{"default":-3,"long":null,"short":null},
             "needsReview":false,"documentId":null,"performer":"담당자","system":"시스템 1"}""";

    /** 과정의 (OBSOLETE 아닌) 할 일 한 건: 상태, 마감, 사유, 확인 필요 */
    private Map<String, Object> task(long courseId, long templateId) {
        return jdbc.sql("""
                        SELECT status, due_date, shift_reason, needs_attention, area_id FROM task
                        WHERE course_id = :c AND template_id = :t AND status <> 'OBSOLETE'""")
                .param("c", courseId).param("t", templateId).query().singleRow();
    }

    private int taskCount(long templateId) {
        return jdbc.sql("SELECT count(*) FROM task WHERE template_id = :t AND status <> 'OBSOLETE'")
                .param("t", templateId).query(Integer.class).single();
    }

    private int auditCount(String action, long templateId) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :a AND target_type = 'TASK_TEMPLATE' AND target_id = :id")
                .param("a", action).param("id", templateId).query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 목록

    @Nested
    @DisplayName("목록 GET /api/admin/templates")
    class ListTemplates {

        @Test
        @DisplayName("관리자: 사업의 템플릿을 명세서 모양으로 준다")
        void list() throws Exception {
            mvc.perform(get("/api/admin/templates").param("business", "사업 1").cookie(loginAs(ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(TEMPLATE_1))
                    .andExpect(jsonPath("$.items[0].templateKey").value("T1"))
                    .andExpect(jsonPath("$.items[0].business").value("사업 1"))
                    .andExpect(jsonPath("$.items[0].area").value("영역 1"))
                    .andExpect(jsonPath("$.items[0].tags[0]").value("태그 1"))
                    .andExpect(jsonPath("$.items[0].baseDate").value("START_DATE"))
                    .andExpect(jsonPath("$.items[0].offsets.default").value(7))
                    .andExpect(jsonPath("$.items[0].offsets.long").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].performer").value(nullValue()))
                    .andExpect(jsonPath("$.items[0].needsReview").value(true))
                    .andExpect(jsonPath("$.items[0].active").value(true));
        }

        @Test
        @DisplayName("리더는 403 FORBIDDEN, 사업 없으면 400")
        void denied() throws Exception {
            mvc.perform(get("/api/admin/templates").param("business", "사업 1").cookie(loginAs(LEADER)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
            mvc.perform(get("/api/admin/templates").cookie(loginAs(ADMIN)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }
    }

    // ------------------------------------------------------------------ 등록

    @Nested
    @DisplayName("등록 POST /api/admin/templates")
    class Create {

        @Test
        @DisplayName("201, 끝나지 않은·보관 안 된 같은 사업 과정에만 할 일 생성 (임시안), 감사 로그")
        void createGeneratesForRunningCourses() throws Exception {
            postJson(ADMIN, "/api/admin/templates", NEW_TEMPLATE)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(2))
                    .andExpect(jsonPath("$.templateKey").value("T2"))
                    .andExpect(jsonPath("$.area").value("영역 2"))
                    .andExpect(jsonPath("$.offsets.default").value(-3))
                    .andExpect(jsonPath("$.system").value("시스템 1"));

            assertThat(taskCount(2)).isEqualTo(1);
            // 종료일 2026-12-31(목) - 3 = 12-28(월)
            Map<String, Object> t = task(RUNNING, 2);
            assertThat(t.get("due_date")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 12, 28)));
            assertThat(t.get("area_id")).isEqualTo(2L);
            assertThat(auditCount("TEMPLATE_CREATE", 2)).isEqualTo(1);
            assertThat(jdbc.sql("SELECT sort_order FROM task_template WHERE id = 2").query(Integer.class).single())
                    .isEqualTo(2);
        }

        @Test
        @DisplayName("같은 사업에 같은 키 → 409 KEY_DUPLICATE (다른 사업은 괜찮다)")
        void duplicateKey() throws Exception {
            postJson(ADMIN, "/api/admin/templates", NEW_TEMPLATE.replace("\"T2\"", "\"T1\""))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("KEY_DUPLICATE"));
            postJson(ADMIN, "/api/admin/templates", NEW_TEMPLATE.replace("\"T2\"", "\"T1\"").replace("사업 1", "사업 2"))
                    .andExpect(status().isCreated());
        }

        @Test
        @DisplayName("오프셋 없음·없는 영역·키 길이 초과·없는 문서 → 400 VALIDATION_FAILED, 저장 안 됨")
        void validation() throws Exception {
            for (String body : List.of(
                    NEW_TEMPLATE.replace("\"default\":-3", "\"default\":null"),
                    NEW_TEMPLATE.replace("영역 2", "없는 영역"),
                    NEW_TEMPLATE.replace("\"T2\"", "\"" + "K".repeat(31) + "\""),
                    NEW_TEMPLATE.replace("\"documentId\":null", "\"documentId\":999"),
                    NEW_TEMPLATE.replace("\"name\":\"할 일 2\",", ""))) {
                postJson(ADMIN, "/api/admin/templates", body)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            }
            assertThat(jdbc.sql("SELECT count(*) FROM task_template").query(Integer.class).single()).isEqualTo(1);
        }

        @Test
        @DisplayName("상시 업무는 오프셋 없이 등록, 마감 없는 할 일 1개")
        void always() throws Exception {
            postJson(ADMIN, "/api/admin/templates",
                    NEW_TEMPLATE.replace("END_DATE", "ALWAYS").replace("\"default\":-3", "\"default\":null"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.offsets.default").value(nullValue()));
            assertThat(task(RUNNING, 2).get("due_date")).isNull();
        }

        @Test
        @DisplayName("리더는 403")
        void leaderDenied() throws Exception {
            postJson(LEADER, "/api/admin/templates", NEW_TEMPLATE).andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 수정

    @Nested
    @DisplayName("수정 PATCH /api/admin/templates/{id} (질의응답 23번)")
    class Update {

        @Test
        @DisplayName("오프셋 변경: 미완료는 다시 계산, 완료는 그대로 두고 확인 필요, 보관·다른 사업은 그대로")
        void offsetChange() throws Exception {
            // 시작일 2026-11-02(월) + 5 = 11-07(토) → 11-06(금), 사유 토요일
            patchTemplate(ADMIN, TEMPLATE_1, "{\"offsets\":{\"default\":5}}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(TEMPLATE_1))
                    .andExpect(jsonPath("$.offsets.default").value(5))
                    .andExpect(jsonPath("$.name").value("할 일 1"))
                    .andExpect(jsonPath("$.affected.recalculatedCount").value(1))
                    .andExpect(jsonPath("$.affected.needsAttentionCount").value(1));

            Map<String, Object> running = task(RUNNING, TEMPLATE_1);
            assertThat(running.get("status")).isEqualTo("TODO");
            assertThat(running.get("due_date")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 11, 6)));
            assertThat(running.get("shift_reason")).isEqualTo("토요일");

            Map<String, Object> ended = task(ENDED, TEMPLATE_1);
            assertThat(ended.get("status")).isEqualTo("DONE");
            assertThat(ended.get("due_date")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 9, 8)));
            assertThat(ended.get("needs_attention")).isEqualTo(true);

            // 보관된 과정·다른 사업 과정에는 새로 생기지 않는다
            assertThat(taskCount(TEMPLATE_1)).isEqualTo(2);
            assertThat(jdbc.sql("SELECT count(*) FROM task WHERE course_id IN (:c)")
                    .param("c", List.of(DELETED, OTHER_BUSINESS)).query(Integer.class).single()).isEqualTo(0);
            assertThat(auditCount("TEMPLATE_UPDATE", TEMPLATE_1)).isEqualTo(1);
        }

        @Test
        @DisplayName("마감과 상관없는 필드(이름·표기 문구)만 바꾸면 재계산 0건, 보낸 null 은 지우기")
        void nameOnly() throws Exception {
            patchTemplate(ADMIN, TEMPLATE_1, "{\"name\":\"새 이름\",\"performer\":\"담당자\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("새 이름"))
                    .andExpect(jsonPath("$.offsets.default").value(7))
                    .andExpect(jsonPath("$.affected.recalculatedCount").value(0))
                    .andExpect(jsonPath("$.affected.needsAttentionCount").value(0));
            patchTemplate(ADMIN, TEMPLATE_1, "{\"performer\":null}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.performer").value(nullValue()))
                    .andExpect(jsonPath("$.name").value("새 이름"));
        }

        @Test
        @DisplayName("프론트가 화면 값 전체(id·affected 등 모르는 필드 포함)를 그대로 보내도 200, 같은 사업명은 괜찮다")
        void fullFormWithUnknownFields() throws Exception {
            patchTemplate(ADMIN, TEMPLATE_1, """
                    {"id":1,"business":"사업 1","templateKey":"T1","name":"할 일 1","stage":"운영","area":"영역 1",
                     "tags":["태그 1"],"baseDate":"START_DATE","offsets":{"default":7,"long":null,"short":null},
                     "needsReview":true,"documentId":null,"performer":null,"system":null,
                     "affected":{"recalculatedCount":0},"somethingNew":"x"}""")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.affected.recalculatedCount").value(0));
        }

        @Test
        @DisplayName("영역 변경은 미완료 할 일의 영역도 바꾼다")
        void areaChange() throws Exception {
            patchTemplate(ADMIN, TEMPLATE_1, "{\"area\":\"영역 2\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.area").value("영역 2"));
            assertThat(task(RUNNING, TEMPLATE_1).get("area_id")).isEqualTo(2L);
            assertThat(task(ENDED, TEMPLATE_1).get("area_id")).isEqualTo(1L);
        }

        @Test
        @DisplayName("없는 템플릿 404, 다른 템플릿의 키로 바꾸기 409, 필수 값 지우기 400, 사업 변경 400")
        void errors() throws Exception {
            patchTemplate(ADMIN, 999, "{\"name\":\"x\"}")
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.message").value("템플릿을 찾을 수 없습니다."));
            postJson(ADMIN, "/api/admin/templates", NEW_TEMPLATE).andExpect(status().isCreated());
            patchTemplate(ADMIN, TEMPLATE_1, "{\"templateKey\":\"T2\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("KEY_DUPLICATE"));
            patchTemplate(ADMIN, TEMPLATE_1, "{\"templateKey\":\"T1\"}").andExpect(status().isOk());
            patchTemplate(ADMIN, TEMPLATE_1, "{\"area\":null}").andExpect(status().isBadRequest());
            patchTemplate(ADMIN, TEMPLATE_1, "{\"offsets\":null}").andExpect(status().isBadRequest());
            patchTemplate(ADMIN, TEMPLATE_1, "{\"business\":\"사업 2\"}").andExpect(status().isBadRequest());
            patchTemplate(LEADER, TEMPLATE_1, "{\"name\":\"x\"}").andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 사용 안 함

    @Nested
    @DisplayName("사용 안 함 PATCH /api/admin/templates/{id} active")
    class Active {

        private int count(long courseId, String status) {
            return jdbc.sql("SELECT count(*) FROM task WHERE course_id = :c AND template_id = :t AND status = :s")
                    .param("c", courseId).param("t", TEMPLATE_1).param("s", status).query(Integer.class).single();
        }

        @Test
        @DisplayName("끄기: 미완료는 OBSOLETE, 완료는 기록 그대로 + 확인 필요, 목록에는 active=false 로 남음, 새 과정에는 안 생김")
        void deactivate() throws Exception {
            patchTemplate(ADMIN, TEMPLATE_1, "{\"active\":false}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(false))
                    .andExpect(jsonPath("$.affected.recalculatedCount").value(1))
                    .andExpect(jsonPath("$.affected.needsAttentionCount").value(1));

            assertThat(count(RUNNING, "OBSOLETE")).isEqualTo(1);
            assertThat(count(RUNNING, "TODO")).isZero();
            Map<String, Object> done = task(ENDED, TEMPLATE_1);
            assertThat(done.get("status")).isEqualTo("DONE");
            assertThat(done.get("needs_attention")).isEqualTo(true);

            mvc.perform(get("/api/admin/templates").param("business", "사업 1").cookie(loginAs(ADMIN)))
                    .andExpect(jsonPath("$.items[0].id").value(TEMPLATE_1))
                    .andExpect(jsonPath("$.items[0].active").value(false));

            jdbc.sql("""
                    INSERT INTO course (business_id, external_key, name, start_date, end_date, length_type, org_unit_id)
                        VALUES (1, 'C-5', '새 과정', '2026-12-01', '2026-12-31', 'SHORT', 1)""").update();
            assertThat(taskGeneration.generateForNewCourse(5)).isZero();
            assertThat(auditCount("TEMPLATE_UPDATE", TEMPLATE_1)).isEqualTo(1);
        }

        @Test
        @DisplayName("다시 켜기: 끝나지 않은 과정에만 다시 생김, 끝난 과정의 완료 기록은 그대로")
        void reactivate() throws Exception {
            patchTemplate(ADMIN, TEMPLATE_1, "{\"active\":false}").andExpect(status().isOk());
            patchTemplate(ADMIN, TEMPLATE_1, "{\"active\":true}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(true))
                    .andExpect(jsonPath("$.affected.recalculatedCount").value(1));

            assertThat(count(RUNNING, "TODO")).isEqualTo(1);
            assertThat(count(RUNNING, "OBSOLETE")).isEqualTo(1);   // 끌 때 정리된 행은 그대로 남음
            assertThat(count(ENDED, "DONE")).isEqualTo(1);
            assertThat(count(ENDED, "TODO")).isZero();
        }

        @Test
        @DisplayName("active 에 null → 400, 같은 값으로 보내면 재계산 0건")
        void validation() throws Exception {
            patchTemplate(ADMIN, TEMPLATE_1, "{\"active\":null}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            patchTemplate(ADMIN, TEMPLATE_1, "{\"active\":true}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.affected.recalculatedCount").value(0))
                    .andExpect(jsonPath("$.affected.needsAttentionCount").value(0));
        }
    }

    // ------------------------------------------------------------------ 미리보기

    @Nested
    @DisplayName("미리보기 POST /api/admin/templates/preview")
    class Preview {

        @Test
        @DisplayName("길이별 마감·계산일·당긴 사유, 오프셋 없는 칸은 null, 저장 안 함")
        void preview() throws Exception {
            // 2026-11-13(금) + 1 = 11-14(토) → 11-13, 사유 토요일 / + 3 = 11-16(월)
            postJson(ADMIN, "/api/admin/templates/preview",
                    "{\"baseDate\":\"END_DATE\",\"offsets\":{\"default\":1,\"long\":3},\"sampleDate\":\"2026-11-13\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.default.dueDate").value("2026-11-13"))
                    .andExpect(jsonPath("$.default.rawDate").value("2026-11-14"))
                    .andExpect(jsonPath("$.default.shiftReason").value("토요일"))
                    .andExpect(jsonPath("$.long.dueDate").value("2026-11-16"))
                    .andExpect(jsonPath("$.long.shiftReason").value(nullValue()))
                    .andExpect(jsonPath("$.short").value(nullValue()));
        }

        @Test
        @DisplayName("상시 업무는 모두 null, 예시 기준일 없으면 400")
        void alwaysAndValidation() throws Exception {
            postJson(ADMIN, "/api/admin/templates/preview",
                    "{\"baseDate\":\"ALWAYS\",\"offsets\":{\"default\":1},\"sampleDate\":\"2026-11-13\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.default").value(nullValue()));
            postJson(ADMIN, "/api/admin/templates/preview", "{\"baseDate\":\"END_DATE\",\"offsets\":{\"default\":1}}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }
    }
}
