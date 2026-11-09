package com.rocket.portal.task.service;

import com.rocket.portal.course.entity.LengthType;
import com.rocket.portal.schedule.BusinessDayCalculator;
import com.rocket.portal.schedule.PlannedTask;
import com.rocket.portal.schedule.TaskPlanner;
import com.rocket.portal.schedule.TemplateRule;
import com.rocket.portal.template.entity.BaseDateType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 과정 하나의 할 일을 처음 만든다 (과정 등록 직후).
 * <p>
 * 순서: 과정 일정 읽기 → 그 사업의 사용 중인 템플릿 + 오프셋 읽기 → 공휴일 읽기
 *      → {@link TaskPlanner} 로 계산 → task INSERT (status TODO)
 * <p>
 * - 예시 데이터 넣기(2차 시드)가 처음 쓰고, 과정 등록 API·CSV 가져오기도 이 서비스를 쓴다.
 * - TODO(과정 등록 API): JPA 엔티티(Course, Task, TaskTemplate)가 생기면 리포지토리로 바꾼다. 계산은 TaskPlanner 그대로.
 * - TODO(일정 변경): 이미 할 일이 있는 과정의 재계산(미완료만 다시 계산, 사라진 주기는 OBSOLETE)은 별도 메서드로 만든다.
 */
@Service
@RequiredArgsConstructor
public class TaskGenerationService {

    private final JdbcClient jdbc;

    /** @return 만든 할 일 수 */
    @Transactional
    public int generateForNewCourse(long courseId) {
        CourseSchedule course = jdbc.sql("SELECT business_id, start_date, end_date FROM course WHERE id = :id")
                .param("id", courseId)
                .query((rs, n) -> new CourseSchedule(rs.getLong("business_id"),
                        rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class)))
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("과정이 없습니다: " + courseId));

        Integer existing = jdbc.sql("SELECT count(*) FROM task WHERE course_id = :id AND status <> 'OBSOLETE'")
                .param("id", courseId).query(Integer.class).single();
        if (existing > 0) {
            throw new IllegalStateException("이미 할 일이 있는 과정입니다 (과정 " + courseId + ", " + existing + "건)");
        }

        TaskPlanner planner = new TaskPlanner(new BusinessDayCalculator(holidays()));
        List<PlannedTask> planned = planner.plan(course.start(), course.end(), activeTemplates(course.businessId()));
        for (PlannedTask t : planned) {
            insert(courseId, t);
        }
        return planned.size();
    }

    private void insert(long courseId, PlannedTask t) {
        Map<String, Object> p = new HashMap<>();
        p.put("courseId", courseId);
        p.put("templateId", t.templateId());
        p.put("areaId", t.areaId());
        p.put("cycleNo", t.cycleNo());
        p.put("cycleStart", t.cycleStartDate());
        p.put("cycleEnd", t.cycleEndDate());
        p.put("calculated", t.calculatedDate());
        p.put("due", t.dueDate());
        p.put("base", t.baseDate());
        p.put("offset", t.offsetDays());
        p.put("reason", t.shiftReason());
        p.put("check", t.requiresLeaderCheck());
        jdbc.sql("""
                INSERT INTO task (course_id, template_id, area_id, cycle_no, cycle_start_date, cycle_end_date,
                                  calculated_date, due_date, base_date, offset_days, shift_reason, requires_leader_check)
                VALUES (:courseId, :templateId, :areaId, :cycleNo, :cycleStart, :cycleEnd,
                        :calculated, :due, :base, :offset, :reason, :check)""")
                .params(p).update();
    }

    /** 사업의 사용 중인 템플릿을 화면 순서(sort_order)대로 */
    private List<TemplateRule> activeTemplates(long businessId) {
        Map<Long, TemplateRow> rows = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT id, area_id, base_date_type, requires_leader_check
                  FROM task_template
                 WHERE business_id = :biz AND is_active
                 ORDER BY sort_order, id""")
                .param("biz", businessId)
                .query((rs, n) -> new TemplateRow(rs.getLong("id"), rs.getObject("area_id", Long.class),
                        BaseDateType.valueOf(rs.getString("base_date_type")), rs.getBoolean("requires_leader_check")))
                .list()
                .forEach(r -> rows.put(r.id(), r));

        Map<Long, Integer> defaults = new HashMap<>();
        Map<Long, Map<LengthType, Integer>> byLength = new HashMap<>();
        jdbc.sql("""
                SELECT o.template_id, o.condition_type, o.condition_value, o.offset_days
                  FROM task_template_offset o
                  JOIN task_template t ON t.id = o.template_id
                 WHERE t.business_id = :biz AND t.is_active""")
                .param("biz", businessId)
                .query(rs -> {
                    long templateId = rs.getLong("template_id");
                    int days = rs.getInt("offset_days");
                    switch (rs.getString("condition_type")) {
                        case "DEFAULT" -> defaults.put(templateId, days);
                        case "LENGTH_TYPE" -> byLength.computeIfAbsent(templateId, k -> new EnumMap<>(LengthType.class))
                                .put(LengthType.valueOf(rs.getString("condition_value")), days);
                        // TODO(확인 필요): 다른 조건 종류가 생기면 여기서 처리
                        default -> throw new IllegalStateException(
                                "알 수 없는 오프셋 조건입니다: " + rs.getString("condition_type") + " (템플릿 " + templateId + ")");
                    }
                });

        List<TemplateRule> rules = new ArrayList<>();
        for (TemplateRow r : rows.values()) {
            rules.add(new TemplateRule(r.id(), r.areaId(), r.base(), r.requiresLeaderCheck(),
                    defaults.get(r.id()), byLength.get(r.id())));
        }
        return rules;
    }

    private Map<LocalDate, String> holidays() {
        Map<LocalDate, String> holidays = new HashMap<>();
        jdbc.sql("SELECT holiday_date, name FROM holiday")
                .query(rs -> {
                    holidays.put(rs.getObject("holiday_date", LocalDate.class), rs.getString("name"));
                });
        return holidays;
    }

    private record CourseSchedule(long businessId, LocalDate start, LocalDate end) {
    }

    private record TemplateRow(long id, Long areaId, BaseDateType base, boolean requiresLeaderCheck) {
    }
}
