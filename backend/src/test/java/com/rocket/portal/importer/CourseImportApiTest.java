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

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 과정 CSV 가져오기 (05-admin-courses.md, 질의응답 27·28·29번, 공통 테스트 C03~C05).
 * 오늘은 2026-11-09(월) KST, 공휴일은 2026-12-25 하나.
 */
@SpringBootTest(properties = {
        "auth.mode=test",
        "auth.test-password=" + CourseImportApiTest.PASSWORD
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CourseImportApiTest.ClockOverride.class})
class CourseImportApiTest {

    /** 테스트 전용 값 (실제 비밀번호 아님) */
    static final String PASSWORD = "test-only-password";
    private static final Instant TODAY = Instant.parse("2026-11-09T00:00:00Z");
    private static final long COURSE_1 = 1, C01_COURSE = 2;
    private static final long C1_DONE = 4;
    private static final String ADMIN = "admin01@example.com", LEADER = "lead01@example.com";

    private static final String HEADER =
            "external_key,business,name,start_date,end_date,capacity,length_type,org_unit,assignee_area1,assignee_area2";
    /** 지금 등록된 그대로의 두 줄 (length_type 은 무시되는 열) */
    private static final String ROW_C1 =
            "C-1,사업 1,과정 1,2026-11-02,2026-12-31,20,단기,조직 단위 1,user01@example.com,gone01@example.com";
    private static final String ROW_C01 =
            "C01,사업 2,과정 C01,2026-11-02,2026-12-24,20,단기,조직 단위 2,user02@example.com,user02@example.com";
    private static final String ROW_NEW =
            "C-NEW,사업 1,새 과정,2026-12-01,2027-05-31,30,장기,조직 단위 1,USER01@example.com;nobody@example.com,";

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
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('user02@example.com', '담당자 2', 'ACTIVE', 2),
                    ('gone01@example.com', '퇴사자 1', 'INACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL),
                    (2, 'LEADER', 'ORG_UNIT', 1),
                    (3, 'ASSIGNEE', NULL, NULL),
                    (4, 'ASSIGNEE', NULL, NULL);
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
                    (1, 1, 'user01@example.com', 3),
                    (1, 2, 'gone01@example.com', 5),
                    (2, 1, 'user02@example.com', 4),
                    (2, 2, 'user02@example.com', 4);
                """).update();
        taskGeneration.generateForNewCourse(COURSE_1);
        taskGeneration.generateForNewCourse(C01_COURSE);
        // C01: 종료일+1 할 일 2건 중 1건 완료
        jdbc.sql("UPDATE task SET status = 'DONE', completed_by = 4, completed_at = now() WHERE template_id = :t")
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

    private static String csv(String... rows) {
        return "﻿" + HEADER + "\r\n" + String.join("\r\n", rows) + "\r\n";
    }

    private ResultActions upload(String as, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/admin/courses/import").file(
                        new MockMultipartFile("file", "courses.csv", "text/csv", bytes))
                .param("dryRun", "true").cookie(loginAs(as)).with(xsrf()));
    }

    private ResultActions preview(String content) throws Exception {
        return upload(ADMIN, content.getBytes(StandardCharsets.UTF_8));
    }

    private long previewJob(String content) throws Exception {
        String body = preview(content).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.jobId")).longValue();
    }

    private ResultActions apply(String as, long jobId) throws Exception {
        return mvc.perform(post("/api/admin/imports/{id}/apply", jobId).cookie(loginAs(as)).with(xsrf()));
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    private int liveTasks() {
        return count("SELECT count(*) FROM task WHERE status <> 'OBSOLETE'");
    }

    // ------------------------------------------------------------------ 양식

    @Nested
    @DisplayName("양식 GET /api/admin/courses/import/template.csv")
    class Template {

        @Test
        @DisplayName("현재 활성 영역 기준 머리글 한 줄, UTF-8 BOM")
        void header() throws Exception {
            mvc.perform(get("/api/admin/courses/import/template.csv").cookie(loginAs(ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Content-Disposition", startsWith("attachment")))
                    .andExpect(content().bytes(("﻿external_key,business,name,start_date,end_date,capacity,"
                            + "org_unit,assignee_area1,assignee_area2\r\n").getBytes(StandardCharsets.UTF_8)));
        }

        @Test
        @DisplayName("관리자만")
        void adminOnly() throws Exception {
            mvc.perform(get("/api/admin/courses/import/template.csv").cookie(loginAs(LEADER)))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 미리보기

    @Nested
    @DisplayName("미리보기 POST /api/admin/courses/import?dryRun=true")
    class Preview {

        @Test
        @DisplayName("추가·그대로·이번 파일에 없음 분류, 저장은 작업 기록만 (과정·할 일 그대로)")
        void classify() throws Exception {
            int tasks = liveTasks();
            preview(csv(ROW_NEW, ROW_C1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.jobId").isNumber())
                    .andExpect(jsonPath("$.summary.add").value(1))
                    .andExpect(jsonPath("$.summary.same").value(1))
                    .andExpect(jsonPath("$.summary.missing").value(1))
                    .andExpect(jsonPath("$.summary.change").value(0))
                    .andExpect(jsonPath("$.summary.error").value(0))
                    .andExpect(jsonPath("$.rows[0].line").value(1))
                    .andExpect(jsonPath("$.rows[0].externalKey").value("C-NEW"))
                    .andExpect(jsonPath("$.rows[0].kind").value("ADD"))
                    .andExpect(jsonPath("$.rows[1].line").value(2))
                    .andExpect(jsonPath("$.rows[1].kind").value("SAME"))
                    // 28번: 이번 파일에 없는 과정은 보여주기만. 보관된 과정(C-OLD)은 빠짐
                    .andExpect(jsonPath("$.rows[2].line").value(nullValue()))
                    .andExpect(jsonPath("$.rows[2].externalKey").value("C01"))
                    .andExpect(jsonPath("$.rows[2].name").value("과정 C01"))
                    .andExpect(jsonPath("$.rows[2].kind").value("MISSING"));

            assertThat(count("SELECT count(*) FROM course")).isEqualTo(3);
            assertThat(liveTasks()).isEqualTo(tasks);
            assertThat(count("SELECT count(*) FROM import_job WHERE status = 'PREVIEW' AND create_count = 1"))
                    .isEqualTo(1);
            assertThat(count("SELECT count(*) FROM import_job_row")).isEqualTo(3);
        }

        @Test
        @DisplayName("29번: 없는 이메일은 오류가 아니라 경고 UNKNOWN_USER (추가 가능)")
        void unknownUserWarning() throws Exception {
            preview(csv(ROW_NEW))
                    .andExpect(jsonPath("$.rows[0].kind").value("ADD"))
                    .andExpect(jsonPath("$.rows[0].errors", empty()))
                    .andExpect(jsonPath("$.rows[0].warnings[*].code", contains("UNKNOWN_USER")));
        }

        @Test
        @DisplayName("C05: 오류 줄은 사유와 함께 오류, 나머지 줄은 그대로 판정")
        void c05ErrorRows() throws Exception {
            preview(csv(
                    "C-0021~1,사업 1,정상 줄 1,2027-02-01,2027-07-30,30,장기,조직 단위 1,user01@example.com,",
                    ",사업 1,외부 키 없는 줄,2027-02-01,2027-07-30,30,장기,조직 단위 1,,",
                    "C-0022~1,사업 2,날짜 형식 틀린 줄,2027/03/02,2027-05-07,20,단기,조직 단위 2,,",
                    "C-0023~1,사업 2,종료일이 시작일보다 빠른 줄,2027-05-10,2027-03-05,20,단기,조직 단위 2,,",
                    "C-0024~1,사업 9,없는 사업 줄,2027-04-05,2027-06-11,20,단기,조직 단위 1,,",
                    "C-0025~1,사업 1,정원이 숫자가 아닌 줄,2027-04-05,2027-09-24,삼십,장기,조직 단위 1,,",
                    "C-0026~1,사업 2,정상 줄 2,2027-06-14,2027-08-20,20,단기,조직 단위 2,,",
                    "C-0027~1,사업 1,날짜 범위 밖 줄,2027-01-04,9999-12-31,20,장기,조직 단위 1,,"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary.add").value(2))
                    .andExpect(jsonPath("$.summary.error").value(6))
                    .andExpect(jsonPath("$.rows[0].kind").value("ADD"))
                    .andExpect(jsonPath("$.rows[1].kind").value("ERROR"))
                    .andExpect(jsonPath("$.rows[1].externalKey").value(""))
                    .andExpect(jsonPath("$.rows[1].errors[*].code", contains("EXTERNAL_KEY_REQUIRED")))
                    .andExpect(jsonPath("$.rows[2].errors[*].code", contains("DATE_FORMAT")))
                    .andExpect(jsonPath("$.rows[3].errors[*].code", contains("END_BEFORE_START")))
                    .andExpect(jsonPath("$.rows[4].errors[*].code", contains("UNKNOWN_BUSINESS")))
                    .andExpect(jsonPath("$.rows[5].errors[*].code", contains("CAPACITY_NOT_NUMBER")))
                    .andExpect(jsonPath("$.rows[6].kind").value("ADD"))
                    .andExpect(jsonPath("$.rows[7].errors[*].code", contains("DATE_OUT_OF_RANGE")))
                    .andExpect(jsonPath("$.rows[7].errors[0].message")
                            .value("날짜는 2000-01-01 ~ 2100-12-31 사이여야 합니다 (end_date: 9999-12-31)."));
        }

        @Test
        @DisplayName("보관된 과정의 외부 키·사업 변경·파일 안 중복 키·없는 조직 단위·이메일 형식은 줄 오류")
        void otherRowErrors() throws Exception {
            preview(csv(
                    "C-OLD,사업 1,보관된 과정,2026-01-05,2026-03-31,20,,조직 단위 1,,",
                    "C-1,사업 2,과정 1,2026-11-02,2026-12-31,20,,조직 단위 1,,",
                    "C-X,사업 1,중복 1,2027-01-04,2027-02-26,,,,,",
                    "C-X,사업 1,중복 2,2027-01-04,2027-02-26,,,조직 단위 9,not-an-email,"))
                    .andExpect(jsonPath("$.rows[0].errors[*].code", contains("EXTERNAL_KEY_ARCHIVED")))
                    .andExpect(jsonPath("$.rows[1].errors[*].code", contains("BUSINESS_CHANGED")))
                    .andExpect(jsonPath("$.rows[2].kind").value("ADD"))
                    .andExpect(jsonPath("$.rows[3].errors[*].code",
                            contains("EXTERNAL_KEY_DUPLICATED", "UNKNOWN_ORG_UNIT", "INVALID_EMAIL")));
        }

        @Test
        @DisplayName("파일 오류: 필수 열 없음·모르는 담당자 열 400, 엑셀·다른 인코딩 400 UNSUPPORTED_FILE_TYPE, 5MB 초과 413")
        void fileErrors() throws Exception {
            preview("external_key,name\r\nC-1,과정 1\r\n")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
            preview("﻿" + HEADER + ",assignee_area9\r\n")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.message", startsWith("알 수 없는 담당자 열입니다: assignee_area9")));
            upload(ADMIN, new byte[]{0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00, (byte) 0xC8})
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILE_TYPE"));
            upload(ADMIN, csv(ROW_C1).getBytes(Charset.forName("EUC-KR")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILE_TYPE"));
            byte[] big = new byte[(int) (5L * 1024 * 1024) + 1];
            Arrays.fill(big, (byte) 'a');
            upload(ADMIN, big)
                    .andExpect(status().is(413))
                    .andExpect(jsonPath("$.error.code").value("FILE_TOO_LARGE"));
            assertThat(count("SELECT count(*) FROM import_job")).isZero();
        }

        @Test
        @DisplayName("dryRun 없거나 false 면 400, 파일 없으면 400, 관리자만")
        void requestErrors() throws Exception {
            mvc.perform(multipart("/api/admin/courses/import").file(
                            new MockMultipartFile("file", "courses.csv", "text/csv", csv(ROW_C1).getBytes(StandardCharsets.UTF_8)))
                            .param("dryRun", "false").cookie(loginAs(ADMIN)).with(xsrf()))
                    .andExpect(status().isBadRequest());
            mvc.perform(multipart("/api/admin/courses/import").param("dryRun", "true")
                            .cookie(loginAs(ADMIN)).with(xsrf()))
                    .andExpect(status().isBadRequest());
            upload(LEADER, csv(ROW_C1).getBytes(StandardCharsets.UTF_8))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ 적용

    @Nested
    @DisplayName("적용 POST /api/admin/imports/{jobId}/apply")
    class Apply {

        @Test
        @DisplayName("C03: 같은 CSV 를 두 번 가져오면 두 번째는 전부 그대로, 할 일 중복 0건")
        void c03SameTwice() throws Exception {
            String file = csv(ROW_C1, ROW_C01, ROW_NEW);
            apply(ADMIN, previewJob(file))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.added").value(1))
                    .andExpect(jsonPath("$.changed").value(0))
                    .andExpect(jsonPath("$.recalculatedTasks").value(0));
            int tasks = liveTasks();
            assertThat(count("SELECT count(*) FROM task t JOIN course c ON c.id = t.course_id"
                    + " WHERE c.external_key = 'C-NEW' AND t.status <> 'OBSOLETE'")).isPositive();
            // 29번: 없는 이메일은 user_id 없이 등록 (미배정), 있는 사람은 연결
            assertThat(jdbc.sql("""
                            SELECT m.email, m.user_id FROM course_area_manager m JOIN course c ON c.id = m.course_id
                             WHERE c.external_key = 'C-NEW' ORDER BY m.id""").query().listOfRows())
                    .extracting(r -> r.get("email"), r -> r.get("user_id"))
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("user01@example.com", 3L),
                            org.assertj.core.groups.Tuple.tuple("nobody@example.com", null));

            preview(file)
                    .andExpect(jsonPath("$.summary.same").value(3))
                    .andExpect(jsonPath("$.summary.add").value(0))
                    .andExpect(jsonPath("$.summary.change").value(0));
            apply(ADMIN, previewJob(file))
                    .andExpect(jsonPath("$.added").value(0))
                    .andExpect(jsonPath("$.changed").value(0));
            assertThat(liveTasks()).isEqualTo(tasks);
            assertThat(count("""
                    SELECT count(*) FROM (SELECT course_id, template_id, cycle_no FROM task WHERE status <> 'OBSOLETE'
                     GROUP BY course_id, template_id, cycle_no HAVING count(*) > 1) d""")).isZero();
        }

        @Test
        @DisplayName("C04: 종료일만 바꾸면 변경 1, C01 규칙으로 미완료만 재계산하고 이력은 IMPORT")
        void c04EndDateOnly() throws Exception {
            String changedC01 = ROW_C01.replace("2026-12-24", "2026-12-31");
            preview(csv(ROW_C1, changedC01))
                    .andExpect(jsonPath("$.summary.change").value(1))
                    .andExpect(jsonPath("$.summary.same").value(1))
                    .andExpect(jsonPath("$.rows[1].kind").value("CHANGE"))
                    .andExpect(jsonPath("$.rows[1].changes.length()").value(1))
                    .andExpect(jsonPath("$.rows[1].changes[0].field").value("endDate"))
                    .andExpect(jsonPath("$.rows[1].changes[0].before").value("2026-12-24"))
                    .andExpect(jsonPath("$.rows[1].changes[0].after").value("2026-12-31"));

            Map<String, Object> doneBefore = jdbc.sql(
                            "SELECT id, due_date FROM task WHERE template_id = :t AND status = 'DONE'")
                    .param("t", C1_DONE).query().singleRow();
            long jobId = previewJob(csv(ROW_C1, changedC01));
            apply(ADMIN, jobId)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.added").value(0))
                    .andExpect(jsonPath("$.changed").value(1))
                    .andExpect(jsonPath("$.recalculatedTasks").value(1));

            // 완료 할 일(C1)은 그대로, 미완료(C2)만 새 종료일 기준으로 재계산
            assertThat(jdbc.sql("SELECT due_date FROM task WHERE id = :id").param("id", doneBefore.get("id"))
                    .query().singleValue()).isEqualTo(doneBefore.get("due_date"));
            assertThat(jdbc.sql("""
                            SELECT source, import_job_id, old_end_date::text, new_end_date::text,
                                   kept_done_task_count, recalculated_task_count, changed_by
                              FROM course_schedule_history WHERE course_id = :c""")
                    .param("c", C01_COURSE).query().singleRow())
                    .containsEntry("source", "IMPORT")
                    .containsEntry("import_job_id", jobId)
                    .containsEntry("old_end_date", "2026-12-24")
                    .containsEntry("new_end_date", "2026-12-31")
                    .containsEntry("kept_done_task_count", 1)
                    .containsEntry("recalculated_task_count", 1)
                    .containsEntry("changed_by", 1L);
            // 감사 로그: 가져오기 1건 + 바뀐 과정 1건
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'COURSE_IMPORT' AND target_id = " + jobId))
                    .isEqualTo(1);
            assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'COURSE_IMPORT_UPDATE' AND target_id = "
                    + C01_COURSE)).isEqualTo(1);
        }

        @Test
        @DisplayName("이름·정원·조직·담당자 변경, 담당자 열이 없는 영역은 그대로, 이번 파일에 없음은 지우지 않음")
        void changeInfoAndAssignees() throws Exception {
            String header = "external_key,business,name,start_date,end_date,capacity,org_unit,assignee_area1";
            String file = header + "\n" + "C-1,사업 1,과정 1 바뀜,2026-11-02,2026-12-31,25,조직 단위 2,user02@example.com\n";
            preview(file)
                    .andExpect(jsonPath("$.rows[0].changes[*].field",
                            contains("name", "capacity", "orgUnit", "assignee_area1")))
                    .andExpect(jsonPath("$.rows[0].changes[3].before").value("user01@example.com"))
                    .andExpect(jsonPath("$.rows[0].changes[3].after").value("user02@example.com"));
            apply(ADMIN, previewJob(file)).andExpect(jsonPath("$.changed").value(1));

            assertThat(jdbc.sql("SELECT name, capacity, org_unit_id FROM course WHERE id = 1").query().singleRow())
                    .containsEntry("name", "과정 1 바뀜").containsEntry("capacity", 25).containsEntry("org_unit_id", 2L);
            assertThat(jdbc.sql("SELECT area_id || ':' || email FROM course_area_manager WHERE course_id = 1 ORDER BY area_id")
                    .query(String.class).list())
                    .containsExactly("1:user02@example.com", "2:gone01@example.com");
            assertThat(count("SELECT count(*) FROM course WHERE external_key = 'C01' AND deleted_at IS NULL"))
                    .isEqualTo(1);
            assertThat(count("SELECT count(*) FROM course WHERE last_imported_at IS NOT NULL")).isEqualTo(1);
        }

        @Test
        @DisplayName("27번·C05: 오류 줄이 하나라도 있으면 422, 아무것도 들어가지 않음")
        void blockedByErrors() throws Exception {
            long jobId = previewJob(csv(ROW_NEW, ",사업 1,외부 키 없는 줄,2027-02-01,2027-07-30,30,,조직 단위 1,,"));
            apply(ADMIN, jobId)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.error.code").value("IMPORT_HAS_ERRORS"));
            assertThat(count("SELECT count(*) FROM course WHERE external_key = 'C-NEW'")).isZero();
            assertThat(count("SELECT count(*) FROM import_job WHERE status = 'PREVIEW'")).isEqualTo(1);
        }

        @Test
        @DisplayName("미리보기 뒤 바뀐 데이터는 다시 판정 (그사이 보관되면 오류 → 422, 그사이 추가되면 그대로)")
        void recheckOnApply() throws Exception {
            long archived = previewJob(csv(ROW_C1));
            jdbc.sql("UPDATE course SET deleted_at = now() WHERE external_key = 'C-1'").update();
            apply(ADMIN, archived).andExpect(status().isUnprocessableContent());

            jdbc.sql("UPDATE course SET deleted_at = NULL WHERE external_key = 'C-1'").update();
            long first = previewJob(csv(ROW_NEW));
            long second = previewJob(csv(ROW_NEW));
            apply(ADMIN, first).andExpect(jsonPath("$.added").value(1));
            apply(ADMIN, second).andExpect(jsonPath("$.added").value(0));
            assertThat(count("SELECT count(*) FROM course WHERE external_key = 'C-NEW'")).isEqualTo(1);
        }

        @Test
        @DisplayName("이미 적용한 작업 409, 없는 작업 404, 관리자만")
        void jobErrors() throws Exception {
            long jobId = previewJob(csv(ROW_C1));
            apply(LEADER, jobId).andExpect(status().isForbidden());
            apply(ADMIN, jobId).andExpect(status().isOk());
            apply(ADMIN, jobId)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error.code").value("IMPORT_NOT_APPLICABLE"));
            apply(ADMIN, 999)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.message").value("가져오기 작업을 찾을 수 없습니다."));
        }
    }

    // ------------------------------------------------------------------ 기록

    @Test
    @DisplayName("기록 GET /api/admin/imports: 최신순, 처리자·상태·건수, 관리자만")
    void history() throws Exception {
        apply(ADMIN, previewJob(csv(ROW_C1, ROW_NEW)));
        previewJob(csv(",사업 1,외부 키 없는 줄,2027-02-01,2027-07-30,30,,조직 단위 1,,"));

        mvc.perform(get("/api/admin/imports").cookie(loginAs(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].status").value("PREVIEW"))
                .andExpect(jsonPath("$.items[0].counts.error").value(1))
                .andExpect(jsonPath("$.items[1].kind").value("COURSE"))
                .andExpect(jsonPath("$.items[1].fileName").value("courses.csv"))
                .andExpect(jsonPath("$.items[1].actor.email").value(ADMIN))
                .andExpect(jsonPath("$.items[1].status").value("APPLIED"))
                .andExpect(jsonPath("$.items[1].counts.add").value(1))
                .andExpect(jsonPath("$.items[1].counts.same").value(1))
                .andExpect(jsonPath("$.items[1].counts.missing").value(1));
        mvc.perform(get("/api/admin/imports").cookie(loginAs(LEADER)))
                .andExpect(status().isForbidden());
    }
}
