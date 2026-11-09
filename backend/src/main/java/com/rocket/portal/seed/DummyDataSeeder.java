package com.rocket.portal.seed;

import com.rocket.portal.common.csv.CsvLabeled;
import com.rocket.portal.common.csv.CsvReader;
import com.rocket.portal.common.csv.CsvRow;
import com.rocket.portal.common.csv.CsvTable;
import com.rocket.portal.master.entity.HolidaySource;
import com.rocket.portal.template.entity.BaseDateType;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 공용 더미 팩(저장소 루트 seed/)을 DB 에 넣는다.
 * <p>
 * 규칙 (더미 팩 README · 인수 조건)
 * - 별도 명령(--seed)으로만 실행. 일반 실행 때는 절대 실행되지 않는다 → {@link SeedCommandRunner}
 * - CSV 열은 이름으로 읽고, 열 이름·값 형식은 바꾸지 않는다
 * - 업무 내용(템플릿 항목명 등)은 시드 파일에만 있고 코드에는 없다
 * - 하나라도 잘못되면 전체를 되돌린다(트랜잭션) — 반쯤 들어간 상태를 남기지 않음
 * <p>
 * 1차: 목록, 사용자·역할, 공휴일, 설정, 문서(메타데이터), 템플릿, Q&A, 의도·예시 질문
 * 2차: 과정 → 할 일 생성 → 처리 기록 → {@link CourseSeeder} (1차가 끝난 뒤 같은 트랜잭션에서)
 */
@Slf4j
@Service
public class DummyDataSeeder {

    private final JdbcClient jdbc;
    private final CourseSeeder courseSeeder;
    private final Path seedRoot;
    private final JsonMapper json = JsonMapper.builder().build();

    public DummyDataSeeder(JdbcClient jdbc, CourseSeeder courseSeeder, @Value("${seed.path}") String seedRoot) {
        this.jdbc = jdbc;
        this.courseSeeder = courseSeeder;
        // 문자열로 받아 직접 경로로 바꾼다 (웹 서버가 뜬 상태에서는 Path 변환이 웹 루트 기준이 되어 실패함)
        this.seedRoot = Path.of(seedRoot).toAbsolutePath().normalize();
    }

    @Transactional
    public Map<String, Integer> seed() {
        if (!Files.isDirectory(seedRoot)) {
            throw new IllegalStateException("시드 폴더가 없습니다: " + seedRoot + " (SEED_PATH 로 지정 가능)");
        }
        ensureEmpty();
        log.info("시드 시작: {}", seedRoot);

        Map<String, Integer> counts = new LinkedHashMap<>();
        Ids ids = new Ids();

        // 순서 중요: 뒤 단계가 앞 단계의 이름 → ID 를 참조한다
        counts.put("business", seedBusinesses(ids));
        counts.put("area", seedAreas(ids));
        counts.put("org_unit", seedOrgUnits(ids));
        counts.put("document", seedDocuments(ids, counts));
        counts.put("app_user", seedUsers(ids, counts));
        counts.put("user_role", seedUserRoles(ids, counts));
        counts.put("holiday", seedHolidays());
        counts.put("setting", seedSettings());
        counts.put("task_template", seedTemplates(ids, counts));
        counts.put("qa", seedQa(ids, counts));
        counts.put("intent", seedIntents(ids));
        counts.put("intent_example", seedIntentExamples(ids));

        // 2차: 과정·할 일·처리 기록 (공휴일·템플릿·사용자가 먼저 있어야 함)
        courseSeeder.seed(counts);

        log.info("시드 완료: {}", counts);
        return counts;
    }

    /** 데이터가 이미 있으면 겹쳐 넣지 않는다. 다시 넣으려면 --seed-reset 먼저. */
    private void ensureEmpty() {
        for (String table : List.of("business", "area", "org_unit", "app_user", "task_template", "document", "qa", "intent", "holiday",
                "course", "task", "completion_log")) {
            Integer count = jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
            if (count > 0) {
                throw new IllegalStateException(
                        "이미 데이터가 있습니다(" + table + " " + count + "건). 다시 넣으려면 먼저 seedReset 을 실행하세요.");
            }
        }
    }

    // ------------------------------------------------------------------ 01_목록

    private int seedBusinesses(Ids ids) {
        CsvTable t = csv("01_목록/businesses.csv").requireColumns("name", "order", "active");
        for (CsvRow r : t.rows()) {
            String name = r.required("name");
            Long id = insert("""
                    INSERT INTO business (name, sort_order, is_active)
                    VALUES (:name, :order, :active) RETURNING id""",
                    Map.of("name", name, "order", orderOf(r), "active", r.getYn("active", true)));
            putUnique(ids.business, name, id, r);
        }
        return t.rows().size();
    }

    private int seedAreas(Ids ids) {
        CsvTable t = csv("01_목록/areas.csv")
                .requireColumns("code", "name", "order", "can_view_other_areas", "active", "delegation_enabled");
        for (CsvRow r : t.rows()) {
            String name = r.required("name");
            Long id = insert("""
                    INSERT INTO area (code, name, sort_order, allow_cross_area_view, delegation_enabled, is_active)
                    VALUES (:code, :name, :order, :crossView, :delegation, :active) RETURNING id""",
                    Map.of("code", r.required("code"), "name", name, "order", orderOf(r),
                            "crossView", r.getYn("can_view_other_areas", false),
                            "delegation", r.getYn("delegation_enabled", false),
                            "active", r.getYn("active", true)));
            putUnique(ids.area, name, id, r);
        }
        return t.rows().size();
    }

    private int seedOrgUnits(Ids ids) {
        CsvTable t = csv("01_목록/org_units.csv").requireColumns("name", "order", "active", "public");
        for (CsvRow r : t.rows()) {
            String name = r.required("name");
            Long id = insert("""
                    INSERT INTO org_unit (name, sort_order, is_active, is_public)
                    VALUES (:name, :order, :active, :public) RETURNING id""",
                    Map.of("name", name, "order", orderOf(r),
                            "active", r.getYn("active", true), "public", r.getYn("public", false)));
            putUnique(ids.orgUnit, name, id, r);
        }
        return t.rows().size();
    }

    // ------------------------------------------------------------------ 08_문서 (템플릿·Q&A·의도가 제목으로 참조하므로 먼저)

    private int seedDocuments(Ids ids, Map<String, Integer> counts) {
        CsvTable t = csv("08_문서/documents.csv")
                .requireColumns("title", "doc_type", "business", "effective_date", "file", "url");

        // 문서 종류: 처음 나온 순서대로
        Set<String> types = new LinkedHashSet<>();
        t.rows().forEach(r -> types.add(r.required("doc_type")));
        Map<String, Long> typeIds = new HashMap<>();
        int order = 1;
        for (String type : types) {
            typeIds.put(type, insert("INSERT INTO document_type (name, sort_order) VALUES (:name, :order) RETURNING id",
                    Map.of("name", type, "order", order++)));
        }
        counts.put("document_type", types.size());

        int links = 0;
        for (CsvRow r : t.rows()) {
            String title = r.required("title");
            String file = r.get("file");
            String url = r.get("url");
            if (file == null && url == null) {
                throw r.error("file 과 url 중 하나는 있어야 합니다");
            }
            Long fileSize = null;
            if (file != null) {
                Path pdf = seedRoot.resolve("08_문서").resolve(file);
                if (!Files.isRegularFile(pdf)) {
                    throw r.error("문서 파일이 없습니다 (" + pdf + ")");
                }
                fileSize = size(pdf);
            }
            // TODO(문서 기능): PDF 를 FILE_STORAGE_PATH 로 복사하고 텍스트 추출(NLP)을 요청한 뒤 file_path·page_count·extract_status 갱신.
            //                  지금은 메타데이터만 넣고, 파일 문서는 추출 전 상태(PROCESSING)로 둔다.
            Map<String, Object> p = new HashMap<>();
            p.put("title", title);
            p.put("typeId", typeIds.get(r.required("doc_type")));
            p.put("effectiveDate", r.getDate("effective_date"));
            p.put("fileName", file);
            p.put("fileSize", fileSize);
            p.put("url", url);
            p.put("status", file != null ? "PROCESSING" : "NOT_APPLICABLE");
            Long id = insert("""
                    INSERT INTO document (title, document_type_id, effective_date, file_name, file_size, external_url, extract_status)
                    VALUES (:title, :typeId, :effectiveDate, :fileName, :fileSize, :url, :status) RETURNING id""", p);
            putUnique(ids.document, title, id, r);

            // 사업이 비어 있으면 모든 사업 공통 문서 → document_business 행 없음
            for (String business : r.getList("business")) {
                jdbc.sql("INSERT INTO document_business (document_id, business_id) VALUES (:doc, :biz)")
                        .param("doc", id).param("biz", ref(ids.business, business, r, "business")).update();
                links++;
            }
        }
        counts.put("document_business", links);
        return t.rows().size();
    }

    // ------------------------------------------------------------------ 02_사용자

    private int seedUsers(Ids ids, Map<String, Integer> counts) {
        CsvTable t = csv("02_사용자/users.csv").requireColumns("email", "name", "status", "org_unit", "areas");
        int areaLinks = 0;
        for (CsvRow r : t.rows()) {
            // 이메일이 로그인 ID 이자 사람 구분 키 (동명이인 있음)
            String email = normalizeEmail(r.required("email"));
            UserStatus status = CsvLabeled.fromCsv(UserStatus.class, r.required("status"), r, "status");
            String orgUnit = r.get("org_unit");

            Map<String, Object> p = new HashMap<>();
            p.put("email", email);
            p.put("name", r.required("name"));
            p.put("status", status.name());
            p.put("orgUnitId", orgUnit == null ? null : ref(ids.orgUnit, orgUnit, r, "org_unit"));
            Long id = insert("""
                    INSERT INTO app_user (email, name, status, org_unit_id)
                    VALUES (:email, :name, :status, :orgUnitId) RETURNING id""", p);
            putUnique(ids.user, email, id, r);

            // 소속 영역은 한 사람당 하나가 원칙(운영 측 답변). user13 의 「영역 1;영역 3」은 예시 오류지만 더미 팩은 고치지 않고 그대로 넣는다
            for (String area : r.getList("areas")) {
                jdbc.sql("INSERT INTO user_area (user_id, area_id) VALUES (:user, :area)")
                        .param("user", id).param("area", ref(ids.area, area, r, "areas")).update();
                areaLinks++;
            }
        }
        counts.put("user_area", areaLinks);
        return t.rows().size();
    }

    private int seedUserRoles(Ids ids, Map<String, Integer> counts) {
        CsvTable t = csv("02_사용자/user_roles.csv").requireColumns("email", "role", "scope_type", "scope_value");
        int inserted = 0;
        int skipped = 0;
        for (CsvRow r : t.rows()) {
            Long userId = ref(ids.user, normalizeEmail(r.required("email")), r, "email");
            String roleLabel = r.required("role");

            // 열람 전용 역할은 만들지 않는다 (운영 측 추가 답변) → 역할 없이 사용자만 둔다
            if (Role.VIEWER_ONLY_CSV_LABEL.equals(roleLabel)) {
                skipped++;
                continue;
            }
            Role role = CsvLabeled.fromCsv(Role.class, roleLabel, r, "role");
            String scopeLabel = r.get("scope_type");
            ScopeType scope = scopeLabel == null ? null : CsvLabeled.fromCsv(ScopeType.class, scopeLabel, r, "scope_type");

            // scope_value: CSV 는 이름, DB 는 ID (조직 단위 ID 또는 영역 ID)
            Long scopeValue = null;
            if (scope == ScopeType.ORG_UNIT) {
                scopeValue = ref(ids.orgUnit, r.required("scope_value"), r, "scope_value");
            } else if (scope == ScopeType.AREA) {
                scopeValue = ref(ids.area, r.required("scope_value"), r, "scope_value");
            }

            Map<String, Object> p = new HashMap<>();
            p.put("userId", userId);
            p.put("role", role.name());
            p.put("scopeType", scope == null ? null : scope.name());
            p.put("scopeValue", scopeValue);
            jdbc.sql("""
                    INSERT INTO user_role (user_id, role, scope_type, scope_value)
                    VALUES (:userId, :role, :scopeType, :scopeValue)""").params(p).update();
            inserted++;
        }
        if (skipped > 0) {
            log.info("열람 전용 {}건은 역할 없이 사용자만 등록했습니다", skipped);
        }
        counts.put("user_role 건너뜀(열람 전용)", skipped);
        return inserted;
    }

    // ------------------------------------------------------------------ 05_공휴일, 06_설정

    private int seedHolidays() {
        CsvTable t = csv("05_공휴일/holidays.csv").requireColumns("date", "name", "source");
        Set<LocalDate> dates = new HashSet<>();
        for (CsvRow r : t.rows()) {
            LocalDate date = r.getDate("date");
            if (date == null) {
                throw r.error("date 값이 비어 있습니다");
            }
            if (!dates.add(date)) {
                throw r.error("같은 날짜가 두 번 있습니다 (" + date + ")");
            }
            HolidaySource source = CsvLabeled.fromCsv(HolidaySource.class, r.required("source"), r, "source");
            jdbc.sql("INSERT INTO holiday (holiday_date, name, source) VALUES (:date, :name, :source)")
                    .param("date", date).param("name", r.required("name")).param("source", source.name()).update();
        }
        return t.rows().size();
    }

    /**
     * settings.json → setting(단일 행, V1 에서 이미 1행 생성) UPDATE.
     * 비밀번호·웹훅 URL·로그인 방식·접속 경로는 환경변수로만 받으므로 넣지 않는다.
     */
    private int seedSettings() {
        Path file = seedRoot.resolve("06_설정/settings.json");
        JsonNode s;
        try {
            s = json.readTree(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException("설정 파일을 읽을 수 없습니다: " + file, e);
        }

        Map<String, Object> p = new HashMap<>();
        p.put("domains", json.writeValueAsString(s.path("allowed_login_domains")));
        p.put("dueSoon", s.path("due_soon_business_days").asInt(3));
        p.put("sendTime", LocalTime.parse(s.path("alert_send_time").asString("09:00")));
        p.put("threshold", s.path("ask_confidence_threshold").asDouble(0.6));
        p.put("candidates", s.path("ask_candidates").asInt(3));
        p.put("timezone", s.path("timezone").asString("Asia/Seoul"));
        return jdbc.sql("""
                UPDATE setting
                   SET allowed_login_domains = CAST(:domains AS jsonb),
                       due_soon_business_days = :dueSoon,
                       alert_send_time = :sendTime,
                       ask_confidence_threshold = :threshold,
                       ask_candidates = :candidates,
                       timezone = :timezone,
                       updated_at = now()
                 WHERE id = 1""").params(p).update();
    }

    // ------------------------------------------------------------------ 04_템플릿

    private int seedTemplates(Ids ids, Map<String, Integer> counts) {
        CsvTable t = csv("04_템플릿/task_templates.csv").requireColumns(
                "business", "template_key", "name", "stage", "area", "tags", "base",
                "offset", "offset_long", "offset_short", "performer", "system", "linked_doc", "review_required");
        Map<Long, Integer> orderByBusiness = new HashMap<>();
        int offsets = 0;

        for (CsvRow r : t.rows()) {
            Long businessId = ref(ids.business, r.required("business"), r, "business");
            BaseDateType base = CsvLabeled.fromCsv(BaseDateType.class, r.required("base"), r, "base");
            String area = r.get("area");
            String linkedDoc = r.get("linked_doc");
            Integer offset = r.getInt("offset");
            Integer offsetLong = r.getInt("offset_long");
            Integer offsetShort = r.getInt("offset_short");

            if (base == BaseDateType.ALWAYS) {
                // 상시 업무는 마감이 없다 → 오프셋이 있으면 잘못된 줄
                if (offset != null || offsetLong != null || offsetShort != null) {
                    throw r.error("상시 업무에는 offset 을 넣지 않습니다");
                }
            } else if (offset == null) {
                throw r.error("offset 값이 비어 있습니다 (상시가 아닌 업무는 필수)");
            }

            Map<String, Object> p = new HashMap<>();
            p.put("businessId", businessId);
            p.put("key", r.required("template_key"));
            p.put("name", r.required("name"));
            p.put("stage", r.required("stage"));        // CSV 값 그대로 저장 (V1 주석)
            p.put("areaId", area == null ? null : ref(ids.area, area, r, "area"));
            p.put("tags", json.writeValueAsString(r.getList("tags")));
            p.put("base", base.name());
            p.put("performer", r.get("performer"));
            p.put("system", r.get("system"));
            p.put("documentId", linkedDoc == null ? null : ref(ids.document, linkedDoc, r, "linked_doc"));
            // 상시 업무는 확인 대상이 아님 (requires_leader_check 항상 false)
            p.put("review", base != BaseDateType.ALWAYS && r.getYn("review_required", false));
            p.put("order", orderByBusiness.merge(businessId, 1, Integer::sum));   // 사업별 CSV 순서
            Long id = insert("""
                    INSERT INTO task_template (business_id, template_key, name, stage, area_id, tags, base_date_type,
                                               performer, system_name, document_id, requires_leader_check, sort_order)
                    VALUES (:businessId, :key, :name, :stage, :areaId, CAST(:tags AS jsonb), :base,
                            :performer, :system, :documentId, :review, :order) RETURNING id""", p);

            // 오프셋: 기본값 + 길이 구분별 값(있을 때만). 과정 길이에 맞는 값이 없으면 기본값을 쓴다.
            if (offset != null) {
                offsets += insertOffset(id, "DEFAULT", "", offset);
            }
            if (offsetLong != null) {
                offsets += insertOffset(id, "LENGTH_TYPE", "LONG", offsetLong);
            }
            if (offsetShort != null) {
                offsets += insertOffset(id, "LENGTH_TYPE", "SHORT", offsetShort);
            }
        }
        counts.put("task_template_offset", offsets);
        return t.rows().size();
    }

    private int insertOffset(Long templateId, String type, String value, int days) {
        return jdbc.sql("""
                INSERT INTO task_template_offset (template_id, condition_type, condition_value, offset_days)
                VALUES (:id, :type, :value, :days)""")
                .param("id", templateId).param("type", type).param("value", value).param("days", days).update();
    }

    // ------------------------------------------------------------------ 07_물어보기

    private int seedQa(Ids ids, Map<String, Integer> counts) {
        CsvTable t = csv("07_물어보기/qa.csv")
                .requireColumns("qa_key", "business", "question", "answer", "source_doc", "source_page");
        int links = 0;
        for (CsvRow r : t.rows()) {
            String key = r.required("qa_key");
            String sourceDoc = r.get("source_doc");
            Map<String, Object> p = new HashMap<>();
            p.put("key", key);
            p.put("question", r.required("question"));
            p.put("answer", r.required("answer"));
            p.put("docId", sourceDoc == null ? null : ref(ids.document, sourceDoc, r, "source_doc"));
            p.put("page", r.getInt("source_page"));
            // 임베딩은 NLP 서비스가 계산해서 채운다 (지금은 NULL)
            Long id = insert("""
                    INSERT INTO qa (qa_key, question, answer, source_document_id, source_page_no)
                    VALUES (:key, :question, :answer, :docId, :page) RETURNING id""", p);
            putUnique(ids.qa, key, id, r);

            // 사업이 비어 있으면 공통 Q&A → qa_business 행 없음
            for (String business : r.getList("business")) {
                jdbc.sql("INSERT INTO qa_business (qa_id, business_id) VALUES (:qa, :biz)")
                        .param("qa", id).param("biz", ref(ids.business, business, r, "business")).update();
                links++;
            }
        }
        counts.put("qa_business", links);
        return t.rows().size();
    }

    private int seedIntents(Ids ids) {
        CsvTable t = csv("07_물어보기/intents.csv").requireColumns("intent_key", "name", "business", "target_type", "target");
        for (CsvRow r : t.rows()) {
            String key = r.required("intent_key");
            String type = r.required("target_type");
            String target = r.required("target");
            String business = r.get("business");

            Map<String, Object> p = new HashMap<>();
            p.put("key", key);
            p.put("name", r.required("name"));
            p.put("businessId", business == null ? null : ref(ids.business, business, r, "business")); // NULL = 모든 사업 공통
            p.put("type", type);
            p.put("qaId", null);
            p.put("docId", null);
            p.put("path", null);
            // 연결 대상: QA → qa_key, DOC → 문서 제목, SCREEN → 화면 경로
            switch (type) {
                case "QA" -> p.put("qaId", ref(ids.qa, target, r, "target"));
                case "DOC" -> p.put("docId", ref(ids.document, target, r, "target"));
                case "SCREEN" -> p.put("path", target);
                default -> throw r.error("target_type 값은 QA, DOC, SCREEN 중 하나여야 합니다 (" + type + ")");
            }
            Long id = insert("""
                    INSERT INTO intent (intent_key, name, business_id, target_type, target_qa_id, target_document_id, target_path)
                    VALUES (:key, :name, :businessId, :type, :qaId, :docId, :path) RETURNING id""", p);
            putUnique(ids.intent, key, id, r);
        }
        return t.rows().size();
    }

    private int seedIntentExamples(Ids ids) {
        CsvTable t = csv("07_물어보기/intent_examples.csv").requireColumns("intent_key", "example");
        for (CsvRow r : t.rows()) {
            // 임베딩은 등록 시 NLP 서비스가 계산 (지금은 NULL)
            jdbc.sql("INSERT INTO intent_example (intent_id, example) VALUES (:intent, :example)")
                    .param("intent", ref(ids.intent, r.required("intent_key"), r, "intent_key"))
                    .param("example", r.required("example"))
                    .update();
        }
        return t.rows().size();
    }

    // ------------------------------------------------------------------ 공통 도우미

    private CsvTable csv(String relative) {
        Path file = seedRoot.resolve(relative);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("시드 파일이 없습니다: " + file);
        }
        return CsvReader.read(file);
    }

    private Long insert(String sql, Map<String, ?> params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    /** 이름으로 ID 찾기. 없으면 그 줄 오류 */
    private static Long ref(Map<String, Long> map, String key, CsvRow r, String column) {
        Long id = map.get(key);
        if (id == null) {
            throw r.error(column + " 값에 해당하는 항목이 없습니다 (" + key + ")");
        }
        return id;
    }

    private static void putUnique(Map<String, Long> map, String key, Long id, CsvRow r) {
        if (map.putIfAbsent(key, id) != null) {
            throw r.error("같은 값이 두 번 있습니다 (" + key + ")");
        }
    }

    private static int orderOf(CsvRow r) {
        Integer order = r.getInt("order");
        return order == null ? 0 : order;
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase();
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 이름(또는 키) → 생성된 ID */
    private static final class Ids {
        final Map<String, Long> business = new HashMap<>();
        final Map<String, Long> area = new HashMap<>();
        final Map<String, Long> orgUnit = new HashMap<>();
        final Map<String, Long> document = new HashMap<>();
        final Map<String, Long> user = new HashMap<>();
        final Map<String, Long> qa = new HashMap<>();
        final Map<String, Long> intent = new HashMap<>();
    }
}
