package com.rocket.portal.seed;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 시드(예시) 데이터 지우기 — <b>개발·시연 환경 전용</b>.
 *
 * 업무 테이블을 모두 비우고 설정·스케줄 기록을 처음 상태로 되돌린다.
 * 실제 운영 데이터와 시드를 섞어 쓰지 않는다는 전제의 "전체 비우기" 방식이다.
 *
 * 남기는 것
 * - flyway_schema_history: 스키마 버전 기록
 * - scheduled_job: 작업 목록은 남기고 실행 기록만 지움
 * 되돌리는 것
 * - setting: 비운 뒤 V1 과 같은 기본 1행을 다시 만든다 (기본값은 스키마 DEFAULT)
 *
 * 테이블 목록은 DB 에서 직접 읽으므로, 마이그레이션으로 테이블이 늘어나도 따로 고칠 필요가 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeedResetService {

    private static final List<String> KEEP = List.of("flyway_schema_history", "scheduled_job");

    private final JdbcClient jdbc;

    @Transactional
    public int reset() {
        List<String> tables = jdbc.sql("""
                        SELECT tablename FROM pg_tables
                         WHERE schemaname = current_schema()
                         ORDER BY tablename""")
                .query(String.class).list()
                .stream().filter(t -> !KEEP.contains(t)).toList();

        String targets = tables.stream().map(t -> '"' + t.replace("\"", "\"\"") + '"').collect(Collectors.joining(", "));
        log.warn("시드 초기화: 테이블 {}개를 비웁니다", tables.size());
        jdbc.sql("TRUNCATE TABLE " + targets + " RESTART IDENTITY CASCADE").update();

        // 설정 단일 행 복구 (V1__init_schema.sql 의 INSERT 와 같음)
        jdbc.sql("INSERT INTO setting (id, allowed_login_domains) VALUES (1, '[]'::jsonb)").update();
        jdbc.sql("""
                UPDATE scheduled_job
                   SET last_run_date = NULL, last_started_at = NULL, last_finished_at = NULL,
                       last_status = NULL, last_message = NULL""").update();
        log.warn("시드 초기화 완료 (세션도 함께 지워져 모두 다시 로그인해야 합니다)");
        return tables.size();
    }
}
