package com.rocket.portal.seed;

import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.support.MutableClock;
import com.rocket.portal.support.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 대용량 예시 데이터 (./gradlew seedLarge). 작은 규모(과정 12개)로 모양만 확인한다.
 * 실제 규모(300개)와 응답 시간은 ./gradlew perfTest ({@link LargeDataPerfTest}).
 * 오늘은 2026-11-17(화) KST.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, LargeDataSeederTest.ClockOverride.class})
class LargeDataSeederTest {

    private static final Instant TODAY = Instant.parse("2026-11-16T15:00:00Z");   // 2026-11-17 00:00 KST
    private static final String LARGE = "SELECT count(*) FROM task t JOIN course c ON c.id = t.course_id WHERE c.external_key LIKE 'L-%' ";

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private SeedResetService reset;
    @Autowired
    private DummyDataSeeder seeder;
    @Autowired
    private LargeDataSeeder largeSeeder;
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
    }

    @Test
    @DisplayName("기본 예시 데이터 위에 과정·담당자·할 일·처리 기록을 더하고, seedReset 한 번으로 모두 지워진다")
    void seedsOnTopOfBaseData() {
        seeder.seed();
        int baseCourses = count("SELECT count(*) FROM course");

        Map<String, Integer> counts = largeSeeder.seed(12);

        assertThat(counts.get("course")).isEqualTo(12);
        assertThat(count("SELECT count(*) FROM course WHERE external_key LIKE 'L-%'")).isEqualTo(12);
        assertThat(count("SELECT count(*) FROM course")).isEqualTo(baseCourses + 12);
        assertThat(counts.get("task")).isEqualTo(count(LARGE)).isGreaterThan(12 * 10);
        // 과정마다 할 일과 담당자가 있다
        assertThat(count("""
                SELECT count(*) FROM course c WHERE c.external_key LIKE 'L-%'
                   AND (NOT EXISTS (SELECT 1 FROM task t WHERE t.course_id = c.id)
                        OR NOT EXISTS (SELECT 1 FROM course_area_manager m WHERE m.course_id = c.id AND m.user_id IS NOT NULL))""")).isZero();
        // 과거·진행 중·앞으로의 과정이 섞인다
        assertThat(count("SELECT count(*) FROM course WHERE external_key LIKE 'L-%' AND end_date < '2026-11-17'")).isPositive();
        assertThat(count("SELECT count(*) FROM course WHERE external_key LIKE 'L-%' AND start_date > '2026-11-17'")).isPositive();

        // 완료는 마감이 지난 할 일만, 처리 기록(COMPLETE)과 task 캐시가 같다
        int done = count(LARGE + "AND t.status = 'DONE'");
        assertThat(done).isEqualTo(counts.get("completion_log COMPLETE")).isPositive();
        assertThat(count(LARGE + "AND t.status = 'DONE' AND (t.due_date >= '2026-11-17' OR t.completed_by IS NULL)")).isZero();
        assertThat(count(LARGE + "AND t.status = 'DONE' AND NOT EXISTS (SELECT 1 FROM completion_log l "
                + "WHERE l.task_id = t.id AND l.action = 'COMPLETE' AND l.actor_id = t.completed_by AND l.acted_at = t.completed_at)")).isZero();
        // 기한 지남(마감 지난 미완료)도 남는다
        assertThat(count(LARGE + "AND t.status = 'TODO' AND t.due_date < '2026-11-17'")).isPositive();
        // 확인은 완료된 리더 확인 대상만, 확인 대기도 남는다
        assertThat(count(LARGE + "AND t.reviewed_by IS NOT NULL")).isEqualTo(counts.get("completion_log REVIEW")).isPositive();
        assertThat(count(LARGE + "AND t.reviewed_by IS NOT NULL AND (t.status <> 'DONE' OR NOT t.requires_leader_check)")).isZero();
        assertThat(count(LARGE + "AND t.status = 'DONE' AND t.requires_leader_check AND t.reviewed_by IS NULL")).isPositive();

        // 두 번 넣지 않는다
        assertThatThrownBy(() -> largeSeeder.seed(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reseedLarge");

        reset.reset();
        assertThat(count("SELECT count(*) FROM course")).isZero();
        assertThat(count("SELECT count(*) FROM completion_log")).isZero();
    }

    @Test
    @DisplayName("기본 예시 데이터가 없으면 아무것도 넣지 않고 멈춘다")
    void requiresBaseData() {
        assertThatThrownBy(() -> largeSeeder.seed(3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("./gradlew seed");
        assertThat(count("SELECT count(*) FROM course")).isZero();
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }
}
