package com.rocket.portal.alert;

import com.rocket.portal.alert.service.AlertDigestService;
import com.rocket.portal.alert.service.AlertJobRunner;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.seed.SeedResetService;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 하루 1회 메신저 알림 (PROJECT_OVERVIEW 4.10, 질의응답 24·30번).
 * 테스트 안에 띄운 가짜 웹훅(디스코드 형식)으로 보낸다. 스케줄러는 꺼 두고 {@link AlertJobRunner} 를 직접 부른다.
 * <pre>
 * 기준: 2026-11-13(금), 임박 3영업일 → 11-13 ~ 11-18 임박, 11-19 ~ 11-20 7일 안
 * 할 일 1  과정 1 영역 1  11-11  기한 지남
 * 할 일 2  과정 1 영역 2  11-17  마감 임박
 * 할 일 3  과정 1 영역 1  11-20  7일 안 → 담당자 목록에만 (운영 측 답변 11/17)
 * 할 일 4  과정 1 상시          (안 보냄)
 * 할 일 5  과정 1 영역 1  11-10  완료 (안 보냄)
 * 할 일 6  과정 2(조직 2) 영역 1  11-12  기한 지남, 담당자 없음 → 관리자만
 * </pre>
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, AlertDigestTest.ClockOverride.class})
class AlertDigestTest {

    private static final Instant FRI_0930 = Instant.parse("2026-11-13T00:30:00Z");
    private static final Instant MON_0930 = Instant.parse("2026-11-16T00:30:00Z");
    private static final LocalDate FRI = LocalDate.of(2026, 11, 13);

    private static final HttpServer WEBHOOK;
    private static final List<String> RECEIVED = new CopyOnWriteArrayList<>();
    private static final AtomicInteger RESPONSE_STATUS = new AtomicInteger(204);
    private static final ObjectMapper JSON = new ObjectMapper();

    static {
        try {
            WEBHOOK = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        WEBHOOK.createContext("/hook", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int status = RESPONSE_STATUS.get();
            if (status < 300) {
                RECEIVED.add(JSON.readTree(body).get("content").asString());
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        WEBHOOK.start();
    }

    @DynamicPropertySource
    static void webhook(DynamicPropertyRegistry registry) {
        registry.add("alert.webhook-url",
                () -> "http://127.0.0.1:" + WEBHOOK.getAddress().getPort() + "/hook");
    }

    @AfterAll
    static void stopWebhook() {
        WEBHOOK.stop(0);
    }

    @Autowired
    private AlertJobRunner runner;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private MutableClock clock;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockOverride {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(FRI_0930, ClockConfig.KST);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(FRI_0930);
        reset.reset();
        RECEIVED.clear();
        RESPONSE_STATUS.set(204);
        jdbc.sql("""
                INSERT INTO org_unit (name, sort_order) VALUES ('조직 단위 1', 1), ('조직 단위 2', 2);
                INSERT INTO area (code, name, sort_order, allow_cross_area_view) VALUES
                    ('area1', '영역 1', 1, false), ('area2', '영역 2', 2, false);
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('admin01@example.com', '관리자 1', 'ACTIVE', NULL),
                    ('lead01@example.com', '리더 1', 'ACTIVE', 1),
                    ('user01@example.com', '담당자 1', 'ACTIVE', 1),
                    ('user02@example.com', '담당자 2', 'ACTIVE', 1),
                    ('user03@example.com', '담당자 3', 'INACTIVE', 1),
                    ('new01@example.com', '대기 1', 'PENDING', NULL);
                INSERT INTO user_area (user_id, area_id) VALUES (3, 1), (4, 2), (5, 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (1, 'ADMIN', 'ALL', NULL), (2, 'LEADER', 'ORG_UNIT', 1),
                    (3, 'ASSIGNEE', NULL, NULL), (4, 'ASSIGNEE', NULL, NULL), (5, 'ASSIGNEE', NULL, NULL);
                INSERT INTO business (name) VALUES ('사업 1');
                INSERT INTO task_template (business_id, template_key, name, stage, area_id, base_date_type, sort_order) VALUES
                    (1, 'T1', '할 일 1', '준비', 1, 'START_DATE', 1),
                    (1, 'T2', '할 일 2', '운영', 2, 'END_DATE', 2),
                    (1, 'T3', '할 일 3', '운영', 1, 'END_DATE', 3),
                    (1, 'TA', '상시 할 일', '상시', 1, 'ALWAYS', 4),
                    (1, 'T5', '할 일 5', '운영', 1, 'END_DATE', 5);
                INSERT INTO course (business_id, external_key, name, start_date, end_date, capacity, length_type, org_unit_id)
                    VALUES (1, 'C-1', '과정 1', '2026-11-02', '2026-12-31', 20, 'SHORT', 1),
                           (1, 'C-2', '과정 2', '2026-11-02', '2026-12-31', 20, 'SHORT', 2);
                INSERT INTO course_area_manager (course_id, area_id, email, user_id) VALUES
                    (1, 1, 'user01@example.com', 3), (1, 2, 'user02@example.com', 4), (1, 1, 'user03@example.com', 5);
                INSERT INTO task (course_id, template_id, area_id, due_date, shift_reason, status) VALUES
                    (1, 1, 1, '2026-11-11', NULL, 'TODO'),
                    (1, 2, 2, '2026-11-17', '토요일', 'TODO'),
                    (1, 3, 1, '2026-11-20', NULL, 'TODO'),
                    (1, 4, 1, NULL, NULL, 'TODO'),
                    (1, 5, 1, '2026-11-10', NULL, 'DONE'),
                    (2, 1, 1, '2026-11-12', NULL, 'TODO');
                """).update();
    }

    private String messageFor(String name) {
        List<String> found = RECEIVED.stream().filter(m -> m.lines().findFirst().orElse("").endsWith("· " + name)).toList();
        assertThat(found).as(name + " 에게 간 알림").hasSize(1);
        return found.getFirst();
    }

    private Map<String, Object> job() {
        return jdbc.sql("SELECT last_run_date, last_status, last_message FROM scheduled_job WHERE job_name = 'ALERT_DIGEST'")
                .query().singleRow();
    }

    private long alertCount(String result) {
        return jdbc.sql("SELECT count(*) FROM alert WHERE result = :r").param("r", result).query(Long.class).single();
    }

    @Test
    @DisplayName("받는 사람마다 한 통: 담당자 내 할 일(7일 안 포함), 리더 과정별 요약, 관리자 담당자별 건수 (운영 측 답변 11/17)")
    void sendsOneDigestPerRecipient() {
        Optional<AlertDigestService.Result> result = runner.runIfDue();

        assertThat(result).hasValueSatisfying(r -> {
            assertThat(r.recipients()).isEqualTo(4);
            assertThat(r.tasks()).isEqualTo(8);
            assertThat(r.success()).isTrue();
        });
        assertThat(RECEIVED).hasSize(4);

        // 관리자: 항목 없이 담당자별 건수. 비활성 담당자(담당자 3)는 빼고, 담당자 없는 과정 2 는 「담당자 없음」
        assertThat(messageFor("관리자 1")).startsWith("[업무관리 포털] 11월 13일(금) 할 일 알림 · 관리자 1")
                .contains("📊 전체 요약 — 기한 지남 2건 · 마감 임박 1건",
                        "· 담당자 1 (user01@example.com) — 기한 지남 1건 · 마감 임박 0건",
                        "· 담당자 2 (user02@example.com) — 기한 지남 0건 · 마감 임박 1건",
                        "· 담당자 없음 — 기한 지남 1건 · 마감 임박 0건")
                .doesNotContain("/ 할 일", "📋", "상시");

        // 리더: 과정별 건수 + 마감 가까운 순 항목 (조직 단위 1 만)
        assertThat(messageFor("리더 1")).contains("📊 리더 요약 — 기한 지남 1건 · 마감 임박 1건",
                        "· 과정 1 — 기한 지남 1건 · 마감 임박 1건",
                        "· [기한 지남] 과정 1 / 할 일 1 (영역 1) — 마감 11월 11일(수)",
                        "· [마감 임박] 과정 1 / 할 일 2 (영역 2) — 마감 11월 17일(화) · 당긴 사유: 토요일")
                .doesNotContain("과정 2", "할 일 3");

        // 담당자: 7일 안 마감도 목록에 (따로 알리지 않고 하루 1회 목록에만)
        assertThat(messageFor("담당자 1")).contains("📋 내 할 일 — 기한 지남 1건 · 마감 임박 0건 · 7일 안 마감 1건",
                        "🔴 기한 지남\n· 과정 1 / 할 일 1 (영역 1)", "🔵 7일 안 마감\n· 과정 1 / 할 일 3 (영역 1) — 마감 11월 20일(금)")
                .doesNotContain("🟠", "📊");
        assertThat(messageFor("담당자 2")).contains("기한 지남 0건 · 마감 임박 1건 · 7일 안 마감 0건", "과정 1 / 할 일 2");
        assertThat(RECEIVED).noneMatch(m -> m.contains("담당자 3") || m.contains("대기 1"));   // 비활성·승인 대기
        assertThat(RECEIVED).noneMatch(m -> m.contains("상시") || m.contains("할 일 5"));      // 상시·완료

        assertThat(alertCount("SUCCESS")).isEqualTo(8);
        assertThat(jdbc.sql("SELECT count(*) FROM alert WHERE stage = 'DUE_WEEK' AND recipient_id = 3")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM alert WHERE channel = 'DISCORD' AND alert_date = '2026-11-13' AND sent_at IS NOT NULL")
                .query(Long.class).single()).isEqualTo(8);
        assertThat(job()).containsEntry("last_status", "SUCCESS")
                .containsEntry("last_run_date", java.sql.Date.valueOf(FRI))
                .containsEntry("last_message", "받는 사람 4명 · 알림 8건");
    }

    @Test
    @DisplayName("영역 리더는 확인할 수 있는 할 일만 알림 (같은 조직 다른 영역은 화면에서 보기만, 알림에서 뺌)")
    void areaLeaderGetsReviewableTasksOnly() {
        jdbc.sql("""
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES ('lead02@example.com', '리더 2', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES (7, 'LEADER', 'AREA', 2);
                """).update();

        runner.runIfDue();
        assertThat(messageFor("리더 2")).contains("📊 리더 요약 — 기한 지남 0건 · 마감 임박 1건", "과정 1 / 할 일 2 (영역 2)")
                .doesNotContain("할 일 1 (영역 1)", "과정 2");
    }

    @Test
    @DisplayName("폐쇄된(전체 공개) 조직 과정: 화면과 같게 모든 리더가 알림을 받음 (10·15번, 팀 결정)")
    void closedOrgGoesToAllLeaders() {
        jdbc.sql("""
                UPDATE org_unit SET is_public = true WHERE id = 2;
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES
                    ('lead03@example.com', '리더 3', 'ACTIVE', 1), ('lead04@example.com', '리더 4', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES
                    (7, 'LEADER', 'AREA', 1), (8, 'LEADER', 'AREA', 2);
                """).update();

        runner.runIfDue();
        // 과정 2(조직 단위 2, 폐쇄)의 영역 1 할 일: 다른 조직 단위 리더·다른 영역 리더도 받음
        assertThat(messageFor("리더 1")).contains("· 과정 2 — 기한 지남 1건", "과정 2 / 할 일 1 (영역 1)");   // 조직 단위 1 리더
        assertThat(messageFor("리더 3")).contains("· 과정 2 — 기한 지남 1건", "과정 2 / 할 일 1 (영역 1)");   // 영역 1 리더
        assertThat(messageFor("리더 4")).contains("· 과정 2 — 기한 지남 1건", "과정 2 / 할 일 1 (영역 1)")    // 영역 2 리더
                .doesNotContain("과정 1 / 할 일 1");   // 보통 조직은 그대로: 같은 조직 다른 영역은 빠짐
        assertThat(messageFor("관리자 1")).contains("· 담당자 없음 — 기한 지남 1건");
    }

    @Test
    @DisplayName("폐쇄되지 않은 다른 조직 과정은 리더 알림에서 빠짐 (11/17 답변: 자기 조직 단위만)")
    void otherOpenOrgIsNotSentToLeader() {
        runner.runIfDue();
        assertThat(messageFor("리더 1")).doesNotContain("과정 2");
    }

    @Test
    @DisplayName("확인 필요(운영 측 답변 11/16): 관리자(건수)·확인 범위 리더(항목)만, 할 일마다 한 번, 다시 완료한 뒤 또 어긋나면 한 번 더")
    void needsAttentionGoesToReviewersOnce() {
        jdbc.sql("""
                UPDATE task SET needs_attention = true, completed_at = '2026-11-10T01:00:00Z' WHERE id = 5;
                INSERT INTO app_user (email, name, status, org_unit_id) VALUES ('lead02@example.com', '리더 2', 'ACTIVE', 1);
                INSERT INTO user_role (user_id, role, scope_type, scope_value) VALUES (7, 'LEADER', 'AREA', 2);
                """).update();

        runner.runIfDue();
        assertThat(messageFor("관리자 1")).contains("🟡 확인 필요 1건 (완료 기록이 바뀐 일정·템플릿과 맞지 않음) — 포털에서 확인하세요.")
                .doesNotContain("할 일 5");
        assertThat(messageFor("리더 1")).contains("🟡 확인 필요", "· 과정 1 / 할 일 5 (영역 1) — 마감 11월 10일(화)");
        assertThat(messageFor("리더 2")).doesNotContain("확인 필요", "할 일 5");   // 영역 2 리더: 같은 조직 영역 1 은 보기만
        assertThat(messageFor("담당자 1")).doesNotContain("확인 필요", "할 일 5");   // 담당자는 받지 않음
        assertThat(jdbc.sql("SELECT count(*) FROM alert WHERE stage = 'NEEDS_ATTENTION' AND result = 'SUCCESS'")
                .query(Long.class).single()).isEqualTo(2);

        RECEIVED.clear();
        clock.set(MON_0930);
        runner.runIfDue();
        assertThat(messageFor("관리자 1")).doesNotContain("확인 필요");   // 매일 다시 보내지 않음

        // 완료 취소 → 다시 완료 → 또 어긋남
        jdbc.sql("UPDATE task SET completed_at = '2026-11-16T00:10:00Z' WHERE id = 5").update();
        RECEIVED.clear();
        clock.set(MON_0930.plus(Duration.ofDays(1)));
        runner.runIfDue();
        assertThat(messageFor("관리자 1")).contains("확인 필요 1건");
        assertThat(messageFor("리더 1")).contains("확인 필요", "할 일 5");
    }

    @Test
    @DisplayName("같은 날 다시 돌려도 보내지 않음 (같은 알림 두 번 금지)")
    void runsOncePerDay() {
        runner.runIfDue();
        clock.advance(Duration.ofHours(3));

        assertThat(runner.runIfDue()).isEmpty();
        assertThat(RECEIVED).hasSize(4);
        assertThat(alertCount("SUCCESS")).isEqualTo(8);
    }

    @Test
    @DisplayName("다음 영업일: 기한 지남·마감 임박·7일 안 모두 다시 (운영 측 답변 11/17: 임박도 매일)")
    void everyBusinessDay() {
        runner.runIfDue();
        RECEIVED.clear();

        clock.set(Instant.parse("2026-11-14T00:30:00Z"));   // 토요일
        assertThat(runner.runIfDue()).isEmpty();

        clock.set(MON_0930);
        assertThat(runner.runIfDue()).hasValueSatisfying(r -> assertThat(r.recipients()).isEqualTo(4));
        assertThat(messageFor("관리자 1")).startsWith("[업무관리 포털] 11월 16일(월)")
                .contains("기한 지남 2건 · 마감 임박 1건");
        assertThat(messageFor("담당자 1")).contains("기한 지남 1건 · 마감 임박 0건 · 7일 안 마감 1건");
        assertThat(messageFor("담당자 2")).contains("마감 임박 1건", "과정 1 / 할 일 2");
        assertThat(jdbc.sql("SELECT count(*) FROM alert WHERE stage = 'DUE_SOON' AND task_id = 2 AND result = 'SUCCESS'")
                .query(Long.class).single()).isEqualTo(6);   // 관리자·리더·담당자 2 × 금·월
    }

    @Test
    @DisplayName("설정 시각 전·주말·공휴일에는 보내지 않음")
    void onlyBusinessDaysAfterSendTime() {
        clock.set(Instant.parse("2026-11-12T23:59:00Z"));   // 금 08:59
        assertThat(runner.runIfDue()).isEmpty();

        jdbc.sql("UPDATE setting SET alert_send_time = '10:00' WHERE id = 1").update();
        clock.set(FRI_0930);
        assertThat(runner.runIfDue()).isEmpty();

        jdbc.sql("INSERT INTO holiday (holiday_date, name, source) VALUES ('2026-11-13', '테스트 휴무일', 'MANUAL')").update();
        clock.set(Instant.parse("2026-11-13T02:00:00Z"));   // 금 11:00, 휴무일
        assertThat(runner.runIfDue()).isEmpty();

        assertThat(RECEIVED).isEmpty();
        assertThat(alertCount("SUCCESS") + alertCount("PENDING") + alertCount("FAIL")).isZero();
        assertThat(job()).containsEntry("last_run_date", null);
    }

    @Test
    @DisplayName("서버가 늦게 켜져도 그날 안이면 바로 보냄 (놓친 실행 재실행)")
    void catchesUpLateInTheDay() {
        clock.set(Instant.parse("2026-11-13T08:00:00Z"));   // 금 17:00
        assertThat(runner.runIfDue()).isPresent();
        assertThat(RECEIVED).hasSize(4);
    }

    @Test
    @DisplayName("발송 실패: 줄과 작업을 FAIL 로 남기고 10분 뒤 실패한 사람에게만 다시 보냄")
    void failureIsRecordedAndRetried() {
        RESPONSE_STATUS.set(500);
        assertThat(runner.runIfDue()).hasValueSatisfying(r -> {
            assertThat(r.failed()).isEqualTo(4);
            assertThat(r.success()).isFalse();
        });
        assertThat(alertCount("FAIL")).isEqualTo(8);
        assertThat(jdbc.sql("SELECT count(*) FROM alert WHERE error_message IS NOT NULL AND sent_at IS NULL")
                .query(Long.class).single()).isEqualTo(8);
        assertThat(job()).containsEntry("last_status", "FAIL");
        assertThat((String) job().get("last_message")).startsWith("받는 사람 4명 · 알림 8건 · 실패 4명").doesNotContain("127.0.0.1");

        RESPONSE_STATUS.set(204);
        clock.advance(Duration.ofMinutes(5));
        assertThat(runner.runIfDue()).isEmpty();

        clock.advance(Duration.ofMinutes(6));
        assertThat(runner.runIfDue()).hasValueSatisfying(r -> assertThat(r.success()).isTrue());
        assertThat(RECEIVED).hasSize(4);
        assertThat(alertCount("SUCCESS")).isEqualTo(8);
        assertThat(alertCount("FAIL")).isZero();

        clock.advance(Duration.ofMinutes(30));
        assertThat(runner.runIfDue()).isEmpty();
        assertThat(RECEIVED).hasSize(4);
    }

    @Test
    @DisplayName("일부만 실패하면 다시 돌릴 때 성공한 사람에게는 안 보냄")
    void retrySkipsAlreadySent() {
        jdbc.sql("""
                INSERT INTO alert (task_id, stage, recipient_id, alert_date, channel, result, sent_at) VALUES
                    (1, 'OVERDUE', 3, '2026-11-13', 'DISCORD', 'SUCCESS', now()),
                    (3, 'DUE_WEEK', 3, '2026-11-13', 'DISCORD', 'SUCCESS', now())""").update();

        assertThat(runner.runIfDue()).hasValueSatisfying(r -> assertThat(r.recipients()).isEqualTo(3));
        assertThat(RECEIVED).noneMatch(m -> m.contains("· 담당자 1\n"));
        assertThat(RECEIVED).noneMatch(m -> m.lines().findFirst().orElse("").endsWith("· 담당자 1"));
    }

    @Nested
    @TestPropertySource(properties = "alert.due-soon-daily=false")
    @DisplayName("마감 임박 한 번만 모드 (ALERT_DUE_SOON_DAILY=false)")
    class DueSoonOnce {

        @Test
        @DisplayName("다음 영업일: 기한 지남은 다시, 임박은 한 번만")
        void dueSoonOnlyOnce() {
            runner.runIfDue();
            RECEIVED.clear();

            clock.set(MON_0930);
            runner.runIfDue();
            assertThat(messageFor("관리자 1")).contains("기한 지남 2건 · 마감 임박 0건");
            assertThat(RECEIVED).noneMatch(m -> m.lines().findFirst().orElse("").endsWith("· 담당자 2"));   // 임박 1건은 금요일에 보냄
        }

        @Test
        @DisplayName("보낸 뒤 마감일이 바뀌거나 완료된 적이 있으면(alert_reset_at) 다시 임박일 때 한 번 더")
        void dueSoonResentAfterReset() {
            runner.runIfDue();                                          // 금: 할 일 2 임박 보냄
            RECEIVED.clear();

            // 월요일 전에 마감일이 바뀜(밀렸다 다시 당겨짐) → 임박 알림 다시
            jdbc.sql("UPDATE task SET alert_reset_at = '2026-11-14T03:00:00Z' WHERE id = 2").update();
            clock.set(MON_0930);
            runner.runIfDue();
            assertThat(messageFor("담당자 2")).contains("마감 임박 1건", "과정 1 / 할 일 2");
            assertThat(messageFor("관리자 1")).contains("기한 지남 2건 · 마감 임박 1건");
            RECEIVED.clear();

            // 그 뒤로는 바뀐 게 없으면 다시 한 번만
            clock.set(Instant.parse("2026-11-17T00:30:00Z"));          // 화 (할 일 3 은 이날 처음 임박이라 보냄)
            runner.runIfDue();
            assertThat(RECEIVED).noneMatch(m -> m.contains("할 일 2"));
            assertThat(RECEIVED).noneMatch(m -> m.lines().findFirst().orElse("").endsWith("· 담당자 2"));
        }

        @Test
        @DisplayName("기준 시각이 마지막 발송보다 앞이면 다시 안 보냄")
        void dueSoonNotResentWhenResetIsOlder() {
            jdbc.sql("UPDATE task SET alert_reset_at = '2026-11-12T03:00:00Z' WHERE id = 2").update();
            runner.runIfDue();
            RECEIVED.clear();

            clock.set(MON_0930);
            runner.runIfDue();
            assertThat(RECEIVED).noneMatch(m -> m.contains("할 일 2") || m.contains("마감 임박 1건"));
        }
    }

    @Test
    @DisplayName("실행 중(RUNNING)으로 남은 작업은 1시간이 지나야 다시 잡음")
    void staleRunningJobIsReclaimed() {
        jdbc.sql("""
                UPDATE scheduled_job SET last_status = 'RUNNING', last_started_at = '2026-11-13T00:20:00Z'
                 WHERE job_name = 'ALERT_DIGEST'""").update();
        assertThat(runner.runIfDue()).isEmpty();

        jdbc.sql("""
                UPDATE scheduled_job SET last_started_at = '2026-11-12T23:20:00Z'
                 WHERE job_name = 'ALERT_DIGEST'""").update();
        assertThat(runner.runIfDue()).isPresent();
        assertThat(job()).containsEntry("last_status", "SUCCESS");
    }
}
