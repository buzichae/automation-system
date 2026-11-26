package com.rocket.portal.importer;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 설정 내보내기·가져오기 (08-admin-system.md GET /api/admin/export, POST /api/admin/import, 기능 F26).
 * 오늘은 2026-11-09(월) KST, 공휴일 없음.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + ConfigTransferApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ConfigTransferApiTest.ClockOverride.class})
class ConfigTransferApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");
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
    @Autowired
    private JsonMapper json;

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
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1);
                INSERT INTO business (name, sort_order) VALUES ('사업 1', 1), ('사업 2', 2);
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, base_date_type, sort_order, is_active) VALUES
                    (1, 'T1', '할 일 T1', '준비', 1, 'START_DATE', 1, true),
                    (1, 'T2', '할 일 T2', '운영', 2, 'END_DATE', 2, true),
                    (1, 'T3', '할 일 T3', '운영', NULL, 'END_DATE', 3, false),
                    (2, 'C1', '할 일 C1', '종료', 1, 'END_DATE', 1, true);
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days) VALUES
                    (1, 'DEFAULT', '', 7), (2, 'DEFAULT', '', 1), (3, 'DEFAULT', '', 0), (4, 'DEFAULT', '', 1);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 20, 'SHORT', 1);
                """).update();
        taskGeneration.generateForNewCourse(1);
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

    private ResultActions export(String as, String kind) throws Exception {
        return mvc.perform(get("/api/admin/export").param("kind", kind).cookie(loginAs(as)));
    }

    private ObjectNode exported(String kind) throws Exception {
        byte[] body = export(ADMIN, kind).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return (ObjectNode) json.readTree(body);
    }

    private ResultActions upload(String as, String kind, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/admin/import").file(
                        new MockMultipartFile("file", "portal-" + kind + ".json", "application/json", bytes))
                .param("kind", kind).param("dryRun", "true").cookie(loginAs(as)).with(xsrf()));
    }

    private ResultActions preview(String kind, ObjectNode root) throws Exception {
        return upload(ADMIN, kind, json.writeValueAsBytes(root));
    }

    private static long jobIdOf(String body) {
        return ((Number) JsonPath.read(body, "$.jobId")).longValue();
    }

    private ResultActions apply(long jobId) throws Exception {
        return mvc.perform(post("/api/admin/imports/{id}/apply", jobId).cookie(loginAs(ADMIN)).with(xsrf()));
    }

    private static ObjectNode find(ArrayNode items, String field, String value) {
        for (var n : items) {
            if (value.equals(n.get(field).asString())) {
                return (ObjectNode) n;
            }
        }
        throw new AssertionError(value + " 없음");
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    // ------------------------------------------------------------------ 내보내기

    @Nested
    @DisplayName("내보내기 GET /api/admin/export")
    class Export {

        @Test
        @DisplayName("템플릿: 사용 안 함 포함 전부, 파일로 내려줌")
        void templates() throws Exception {
            export(ADMIN, "templates")
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Disposition", containsString("portal-templates-20261109.json")))
                    .andExpect(jsonPath("$.format").value("portal-config"))
                    .andExpect(jsonPath("$.version").value(1))
                    .andExpect(jsonPath("$.kind").value("templates"))
                    .andExpect(jsonPath("$.templates.length()").value(4))
                    .andExpect(jsonPath("$.templates[0].business").value("사업 1"))
                    .andExpect(jsonPath("$.templates[0].templateKey").value("T1"))
                    .andExpect(jsonPath("$.templates[0].offsets.default").value(7))
                    .andExpect(jsonPath("$.templates[0].id").doesNotExist())
                    .andExpect(jsonPath("$.templates[2].active").value(false));
        }

        @Test
        @DisplayName("목록·설정: 비밀값과 읽기 전용 설정은 넣지 않음")
        void listsAndSettings() throws Exception {
            export(ADMIN, "lists")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.businesses.length()").value(2))
                    .andExpect(jsonPath("$.orgUnits[0].name").value("조직 단위 1"))
                    .andExpect(jsonPath("$.areas[1].code").value("area2"));
            export(ADMIN, "settings")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.settings.dueSoonBusinessDays").exists())
                    .andExpect(jsonPath("$.settings.webhookConfigured").doesNotExist())
                    .andExpect(jsonPath("$.settings.authMode").doesNotExist());
        }

        @Test
        @DisplayName("kind 가 없거나 모르면 400, 리더는 403")
        void rejects() throws Exception {
            export(ADMIN, "intents").andExpect(status().isBadRequest());
            mvc.perform(get("/api/admin/export").cookie(loginAs(ADMIN))).andExpect(status().isBadRequest());
            export(LEADER, "templates").andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 템플릿

    @Nested
    @DisplayName("템플릿 가져오기")
    class Templates {

        @Test
        @DisplayName("내보낸 파일 그대로 → 모두 그대로, 적용해도 바뀌는 것 없음")
        void roundTrip() throws Exception {
            long jobId = jobIdOf(preview("templates", exported("templates"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            apply(jobId)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.added").value(0))
                    .andExpect(jsonPath("$.changed").value(0));
            assertThat(count("SELECT unchanged_count FROM import_job WHERE id = " + jobId)).isEqualTo(4);
            assertThat(count("SELECT count(*) FROM audit_log WHERE action LIKE 'TEMPLATE%'")).isZero();
        }

        @Test
        @DisplayName("오프셋 변경·추가·파일에 없음 → 미완료 할 일 재계산, 없는 항목은 그대로")
        void changeAddMissing() throws Exception {
            ObjectNode root = exported("templates");
            ArrayNode items = (ArrayNode) root.get("templates");
            ((ObjectNode) find(items, "templateKey", "T1").get("offsets")).put("default", 10);
            for (int i = 0; i < items.size(); i++) {
                if ("T2".equals(items.get(i).get("templateKey").asString())) {
                    items.remove(i);
                    break;
                }
            }
            ObjectNode added = find(items, "templateKey", "T1").deepCopy();
            added.put("templateKey", "T9").put("name", "할 일 T9").put("active", false);
            items.add(added);

            String body = preview("templates", root)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.kind").value("templates"))
                    .andExpect(jsonPath("$.changes[0].target").value("templates"))
                    .andExpect(jsonPath("$.changes[0].add").value(1))
                    .andExpect(jsonPath("$.changes[0].change").value(1))
                    .andExpect(jsonPath("$.changes[0].same").value(2))
                    .andExpect(jsonPath("$.changes[0].missing").value(1))
                    .andExpect(jsonPath("$.changes[0].error").value(0))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'CHANGE')].key").value(hasItem("사업 1 / T1")))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'CHANGE')].changes[0].field").value(hasItem("offsets")))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'MISSING')].key").value(hasItem("사업 1 / T2")))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'MISSING')].line").value(hasItem(nullValue())))
                    .andReturn().getResponse().getContentAsString();
            long jobId = jobIdOf(body);

            apply(jobId)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.added").value(1))
                    .andExpect(jsonPath("$.changed").value(1))
                    .andExpect(jsonPath("$.recalculatedTasks").value(1));

            // T1: 시작일 2026-11-02 + 10 = 11-12(목)
            assertThat(jdbc.sql("SELECT due_date FROM task WHERE template_id = 1 AND status <> 'OBSOLETE'")
                    .query(LocalDate.class).single()).isEqualTo(LocalDate.of(2026, 11, 12));
            // 파일에 없던 T2 는 그대로 사용
            assertThat(count("SELECT count(*) FROM task_template WHERE template_key = 'T2' AND is_active")).isEqualTo(1);
            // 추가한 T9 는 파일대로 사용 안 함
            assertThat(count("SELECT count(*) FROM task_template WHERE template_key = 'T9' AND NOT is_active")).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'CONFIG_IMPORT' AND target_id = " + jobId))
                    .isEqualTo(1);
            assertThat(jdbc.sql("SELECT status FROM import_job WHERE id = :id").param("id", jobId)
                    .query(String.class).single()).isEqualTo("APPLIED");
            apply(jobId).andExpect(status().isConflict());

            mvc.perform(get("/api/admin/imports").cookie(loginAs(ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].kind").value("TEMPLATE"));
        }

        @Test
        @DisplayName("없는 사업·영역 → 오류, lists 먼저 가져오라고 안내하고 적용은 422")
        void unknownBusiness() throws Exception {
            ObjectNode root = exported("templates");
            ArrayNode items = (ArrayNode) root.get("templates");
            ObjectNode t = find(items, "templateKey", "T1");
            t.put("business", "사업 9");
            find(items, "templateKey", "T2").put("area", "영역 9");

            String body = preview("templates", root)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.changes[0].error").value(2))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'ERROR')].errors[0].code")
                            .value(hasItem("UNKNOWN_BUSINESS")))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'ERROR')].errors[0].code")
                            .value(hasItem("UNKNOWN_AREA")))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'ERROR')].errors[0].message")
                            .value(hasItem(containsString("lists"))))
                    .andReturn().getResponse().getContentAsString();
            long jobId = jobIdOf(body);
            apply(jobId).andExpect(status().isUnprocessableContent());
            assertThat(count("SELECT count(*) FROM business")).isEqualTo(2);
        }

        @Test
        @DisplayName("파일 안에 같은 키 두 번 → 오류")
        void duplicateInFile() throws Exception {
            ObjectNode root = exported("templates");
            ArrayNode items = (ArrayNode) root.get("templates");
            items.add(find(items, "templateKey", "T1").deepCopy());
            preview("templates", root)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.changes[0].error").value(1))
                    .andExpect(jsonPath("$.rows[?(@.kind == 'ERROR')].errors[0].code")
                            .value(hasItem("DUPLICATED_IN_FILE")));
        }
    }

    // ------------------------------------------------------------------ 목록

    @Test
    @DisplayName("목록: 사업 추가·영역 이름 변경·조직 공개 변경을 사업 → 조직 → 영역 순서로 적용")
    void lists() throws Exception {
        ObjectNode root = exported("lists");
        ArrayNode businesses = (ArrayNode) root.get("businesses");
        businesses.addObject().put("name", "사업 3").put("order", 3).put("active", true);
        find((ArrayNode) root.get("orgUnits"), "name", "조직 단위 2").put("isPublic", true);
        find((ArrayNode) root.get("areas"), "code", "area2").put("name", "영역 둘");

        String body = preview("lists", root)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes.length()").value(3))
                .andExpect(jsonPath("$.changes[0].target").value("businesses"))
                .andExpect(jsonPath("$.changes[0].add").value(1))
                .andExpect(jsonPath("$.changes[1].change").value(1))
                .andExpect(jsonPath("$.changes[2].change").value(1))
                .andReturn().getResponse().getContentAsString();
        apply(jobIdOf(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(1))
                .andExpect(jsonPath("$.changed").value(2));

        assertThat(count("SELECT count(*) FROM business WHERE name = '사업 3'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM org_unit WHERE name = '조직 단위 2' AND is_public")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM area WHERE code = 'area2' AND name = '영역 둘'")).isEqualTo(1);
    }

    @Test
    @DisplayName("목록: 다른 영역이 쓰는 이름 → 오류")
    void listsAreaNameTaken() throws Exception {
        ObjectNode root = exported("lists");
        find((ArrayNode) root.get("areas"), "code", "area2").put("name", "영역 1");
        preview("lists", root)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes[2].error").value(1))
                .andExpect(jsonPath("$.rows[?(@.kind == 'ERROR')].errors[0].code").value(hasItem("NAME_DUPLICATED")));
    }

    // ------------------------------------------------------------------ 설정

    @Test
    @DisplayName("설정: 바뀐 항목만 적용, 틀린 값은 오류 줄")
    void settings() throws Exception {
        ObjectNode root = exported("settings");
        ObjectNode s = (ObjectNode) root.get("settings");
        s.put("dueSoonBusinessDays", 5);
        s.putArray("allowedDomains").add("Example.com");

        String body = preview("settings", root)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes[0].change").value(1))
                .andExpect(jsonPath("$.rows[0].changes[*].field").value(hasItem("dueSoonBusinessDays")))
                .andExpect(jsonPath("$.rows[0].changes[*].field").value(not(hasItem("alertSendTime"))))
                .andReturn().getResponse().getContentAsString();
        apply(jobIdOf(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(1));
        assertThat(count("SELECT due_soon_business_days FROM setting")).isEqualTo(5);
        assertThat(jdbc.sql("SELECT allowed_login_domains::text FROM setting").query(String.class).single())
                .isEqualTo("[\"example.com\"]");

        s.put("dueSoonBusinessDays", 99);
        preview("settings", root)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes[0].error").value(1))
                .andExpect(jsonPath("$.rows[0].errors[0].code").value("INVALID_VALUE"));
    }

    // ------------------------------------------------------------------ 파일·요청 검사

    @Test
    @DisplayName("파일 검사: JSON 아님·형식 다름·버전 다름·종류 다름·dryRun 없음·리더")
    void rejects() throws Exception {
        upload(ADMIN, "templates", "external_key,name\r\n".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILE_TYPE"));
        upload(ADMIN, "templates", "{\"format\":\"other\"}".getBytes(StandardCharsets.UTF_8))
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILE_TYPE"));

        ObjectNode root = exported("templates");
        root.put("version", 2);
        preview("templates", root).andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILE_TYPE"));

        preview("lists", exported("templates"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.message").value(containsString("kind=templates")));

        mvc.perform(multipart("/api/admin/import").file(new MockMultipartFile("file", "a.json", "application/json",
                                json.writeValueAsBytes(exported("templates"))))
                        .param("kind", "templates").cookie(loginAs(ADMIN)).with(xsrf()))
                .andExpect(status().isBadRequest());

        upload(LEADER, "templates", json.writeValueAsBytes(exported("templates")))
                .andExpect(status().isForbidden());
        assertThat(count("SELECT count(*) FROM import_job")).isZero();
    }
}
