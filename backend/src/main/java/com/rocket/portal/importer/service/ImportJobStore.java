package com.rocket.portal.importer.service;

import com.rocket.portal.common.response.PageResponse;
import com.rocket.portal.importer.dto.ImportCounts;
import com.rocket.portal.importer.dto.ImportJobResponse;
import com.rocket.portal.importer.service.CourseCsvAnalyzer.RawRow;
import com.rocket.portal.importer.service.CourseCsvAnalyzer.Result;
import com.rocket.portal.task.dto.TaskPerson;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

/**
 * 가져오기 작업 저장 (import_job, import_job_row). 줄마다 원래 값(raw_data)을 남겨 적용할 때 다시 판정한다.
 */
@Component
@RequiredArgsConstructor
public class ImportJobStore {

    static final String TYPE_COURSE = "COURSE";
    static final String STATUS_PREVIEW = "PREVIEW";
    static final String STATUS_APPLIED = "APPLIED";
    private static final int MAX_ROW_KEY_LENGTH = 100;

    private static final String HISTORY_SQL = """
            SELECT j.id, j.job_type, j.file_name, j.status, j.created_at, j.applied_at,
                   j.create_count, j.update_count, j.unchanged_count, j.missing_count, j.error_count,
                   u.email, u.name
              FROM import_job j
              LEFT JOIN app_user u ON u.id = j.actor_id
             ORDER BY j.id DESC
             LIMIT :limit OFFSET :offset""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    /** 잠근 작업 (적용 중복 방지) */
    public record Job(long id, String fileName, String status, int errorCount) {
    }

    public long createJob(String fileName, long actorId, int total, ImportCounts counts) {
        return createJob(TYPE_COURSE, fileName, actorId, total, counts);
    }

    /** @param type COURSE · TEMPLATE · LIST · SETTING (import_job.job_type) */
    public long createJob(String type, String fileName, long actorId, int total, ImportCounts counts) {
        return jdbc.sql("""
                        INSERT INTO import_job (job_type, file_name, actor_id, status, total_count, create_count,
                                                update_count, unchanged_count, error_count, missing_count)
                        VALUES (:type, :fileName, :actorId, :status, :total, :add, :change, :same, :error, :missing)
                        RETURNING id""")
                .param("type", type).param("fileName", fileName).param("actorId", actorId)
                .param("status", STATUS_PREVIEW).param("total", total)
                .param("add", counts.add()).param("change", counts.change()).param("same", counts.same())
                .param("error", counts.error()).param("missing", counts.missing())
                .query(Long.class).single();
    }

    public void insertRows(long jobId, List<Result> results) {
        for (Result r : results) {
            insertRow(jobId, r.line(), r.externalKey(), r.kind().name(), r.errors(), r.warnings(), r.raw(), r.changes());
        }
    }

    /** 줄 하나. 값은 JSON 으로 저장한다 (raw 는 적용할 때 다시 판정하는 원래 값) */
    public void insertRow(long jobId, int rowNo, String key, String result, Object errors, Object warnings, Object raw,
                          Object diff) {
        jdbc.sql("""
                        INSERT INTO import_job_row (job_id, row_no, row_key, result, errors, warnings, raw_data, diff)
                        VALUES (:jobId, :rowNo, :rowKey, :result, CAST(:errors AS jsonb), CAST(:warnings AS jsonb),
                                CAST(:raw AS jsonb), CAST(:diff AS jsonb))""")
                .param("jobId", jobId)
                .param("rowNo", rowNo)
                .param("rowKey", key == null || key.isEmpty() ? null
                        : key.substring(0, Math.min(key.length(), MAX_ROW_KEY_LENGTH)))
                .param("result", result)
                .param("errors", json.writeValueAsString(errors))
                .param("warnings", json.writeValueAsString(warnings))
                .param("raw", json.writeValueAsString(raw))
                .param("diff", json.writeValueAsString(diff))
                .update();
    }

    /** 작업 종류 (적용 API 가 종류별 서비스로 나눌 때). 없으면 빈 값 */
    public Optional<String> jobType(long jobId) {
        return jdbc.sql("SELECT job_type FROM import_job WHERE id = :id").param("id", jobId).query(String.class).optional();
    }

    /** 과정 가져오기 작업을 잠그고 읽는다. 없으면 빈 값 */
    public Optional<Job> lockCourseJob(long jobId) {
        return lockJob(jobId, TYPE_COURSE);
    }

    /** 그 종류의 작업을 잠그고 읽는다 (적용 중복 방지). 없으면 빈 값 */
    public Optional<Job> lockJob(long jobId, String type) {
        return jdbc.sql("""
                        SELECT id, file_name, status, error_count FROM import_job
                         WHERE id = :id AND job_type = :type FOR UPDATE""")
                .param("id", jobId).param("type", type)
                .query((rs, n) -> new Job(rs.getLong("id"), rs.getString("file_name"), rs.getString("status"),
                        rs.getInt("error_count")))
                .optional();
    }

    /** 파일 줄의 원래 값 (「이번 파일에 없음」 제외), 줄 순서 */
    public List<RawRow> rawRows(long jobId) {
        TypeReference<LinkedHashMap<String, String>> type = new TypeReference<>() {
        };
        return jdbc.sql("SELECT row_no, raw_data::text AS raw FROM import_job_row WHERE job_id = :id AND row_no > 0"
                        + " ORDER BY row_no")
                .param("id", jobId)
                .query((rs, n) -> new RawRow(rs.getInt("row_no"), json.readValue(rs.getString("raw"), type)))
                .list();
    }

    /** 파일 줄의 원래 값 JSON 문자열 (「이번 파일에 없음」 제외), 줄 순서. 설정 가져오기용 */
    public List<String> rawJson(long jobId) {
        return jdbc.sql("SELECT raw_data::text FROM import_job_row WHERE job_id = :id AND row_no > 0 ORDER BY row_no")
                .param("id", jobId).query(String.class).list();
    }

    /** 적용 완료. 건수는 적용할 때 다시 판정한 값으로 */
    public void markApplied(long jobId, OffsetDateTime at, ImportCounts counts) {
        jdbc.sql("""
                        UPDATE import_job SET status = :status, applied_at = :at, create_count = :add,
                               update_count = :change, unchanged_count = :same, missing_count = :missing,
                               error_count = :error
                         WHERE id = :id""")
                .param("status", STATUS_APPLIED).param("at", at)
                .param("add", counts.add()).param("change", counts.change()).param("same", counts.same())
                .param("missing", counts.missing()).param("error", counts.error()).param("id", jobId)
                .update();
    }

    public PageResponse<ImportJobResponse> history(int page, int size) {
        long total = jdbc.sql("SELECT count(*) FROM import_job").query(Long.class).single();
        List<ImportJobResponse> items = jdbc.sql(HISTORY_SQL)
                .param("limit", size).param("offset", (long) (page - 1) * size)
                .query((rs, n) -> {
                    OffsetDateTime applied = rs.getObject("applied_at", OffsetDateTime.class);
                    String email = rs.getString("email");
                    return new ImportJobResponse(rs.getLong("id"), rs.getString("job_type"),
                            rs.getString("file_name"),
                            email == null ? null : new TaskPerson(email, rs.getString("name")),
                            applied != null ? applied : rs.getObject("created_at", OffsetDateTime.class),
                            rs.getString("status"),
                            new ImportCounts(rs.getInt("create_count"), rs.getInt("update_count"),
                                    rs.getInt("unchanged_count"), rs.getInt("missing_count"),
                                    rs.getInt("error_count")));
                })
                .list();
        return new PageResponse<>(items, page, size, total);
    }
}
