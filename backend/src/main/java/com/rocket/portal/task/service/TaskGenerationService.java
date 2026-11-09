package com.rocket.portal.task.service;

import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.master.service.HolidayService;
import com.rocket.portal.schedule.BusinessDayCalculator;
import com.rocket.portal.schedule.PlannedTask;
import com.rocket.portal.schedule.TaskPlanner;
import com.rocket.portal.schedule.TemplateRule;
import com.rocket.portal.task.entity.Task;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.task.repository.TaskRepository;
import com.rocket.portal.template.entity.TaskTemplate;
import com.rocket.portal.template.repository.TaskTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 할 일 만들기와 다시 맞추기. 계산은 {@link TaskPlanner}(순수 클래스), 이 서비스는 DB 와 맞추는 일만 한다.
 * <p>
 * 맞추기 규칙 (질의응답 23·26번, CLAUDE.md 「핵심 업무 규칙」). 할 일은 (템플릿, 주기 번호)로 짝을 짓는다.
 * <pre>
 * 새 계산에 있고 DB 에 없음         → 새로 만든다
 * 미완료(TODO)                     → 새 계산 값으로 바꾼다 (마감·사유·영역 등)
 * 미완료인데 새 계산에 없음          → OBSOLETE (지우지 않음)
 * 완료(DONE)                       → 기록은 그대로. 새 계산과 다르거나 새 계산에 없으면 needs_attention
 * </pre>
 * 쓰는 곳: 예시 데이터 넣기·과정 등록(처음 만들기), 템플릿 등록·수정, 과정 일정 변경(다음 단계)
 */
@Service
@RequiredArgsConstructor
public class TaskGenerationService {

    private final CourseRepository courses;
    private final TaskRepository tasks;
    private final TaskTemplateRepository templates;
    private final HolidayService holidayService;
    private final Clock clock;

    /**
     * 맞추기 결과.
     *
     * @param created   새로 만든 할 일
     * @param updated   새 계산 값으로 바꾼 미완료 할 일
     * @param obsoleted 필요 없어져 OBSOLETE 로 바꾼 미완료 할 일
     * @param flagged   새 계산과 어긋나 확인 필요가 된 완료 할 일
     */
    public record SyncResult(int created, int updated, int obsoleted, int flagged) {

        public static final SyncResult EMPTY = new SyncResult(0, 0, 0, 0);

        /** 다시 계산된 미완료 할 일 수 (만들기·바꾸기·OBSOLETE) */
        public int recalculated() {
            return created + updated + obsoleted;
        }

        SyncResult plus(SyncResult o) {
            return new SyncResult(created + o.created, updated + o.updated, obsoleted + o.obsoleted, flagged + o.flagged);
        }
    }

    /**
     * 과정 하나의 할 일을 처음 만든다 (예시 데이터 넣기, 과정 등록). 그 사업의 사용 중인 템플릿 전부.
     *
     * @return 만든 할 일 수
     */
    @Transactional
    public int generateForNewCourse(long courseId) {
        Course course = courses.findById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("과정이 없습니다: " + courseId));
        List<Task> existing = tasks.findByCourseIdAndStatusNot(courseId, TaskStatus.OBSOLETE);
        if (!existing.isEmpty()) {
            throw new IllegalStateException("이미 할 일이 있는 과정입니다 (과정 " + courseId + ", " + existing.size() + "건)");
        }
        List<TemplateRule> rules = templates.findByBusinessIdAndActiveTrueOrderBySortOrderAscIdAsc(course.getBusinessId())
                .stream().map(TaskTemplate::toRule).toList();
        return sync(course, rules, null, planner(), OffsetDateTime.now(clock)).created();
    }

    /**
     * 템플릿 하나가 등록·수정되었을 때 그 템플릿의 할 일만 맞춘다 (질의응답 23번: 미완료에는 적용, 완료는 어긋나면 확인 필요).
     *
     * @param targets 맞출 과정들 (등록은 끝나지 않은 과정, 수정은 보관되지 않은 모든 과정)
     */
    @Transactional
    public SyncResult syncTemplate(TaskTemplate template, List<Course> targets) {
        TaskPlanner planner = planner();
        OffsetDateTime now = OffsetDateTime.now(clock);
        List<TemplateRule> rules = template.isActive() ? List.of(template.toRule()) : List.of();
        SyncResult total = SyncResult.EMPTY;
        for (Course course : targets) {
            total = total.plus(sync(course, rules, Set.of(template.getId()), planner, now));
        }
        return total;
    }

    /**
     * @param rules     이 과정에 적용할 템플릿들
     * @param templateScope 이 템플릿들의 할 일만 맞춘다. null 이면 과정의 모든 할 일
     */
    private SyncResult sync(Course course, List<TemplateRule> rules, Set<Long> templateScope,
                            TaskPlanner planner, OffsetDateTime now) {
        Map<Key, PlannedTask> planned = new HashMap<>();
        for (PlannedTask p : planner.plan(course.getStartDate(), course.getEndDate(), rules)) {
            planned.put(new Key(p.templateId(), p.cycleNo()), p);
        }

        int updated = 0, obsoleted = 0, flagged = 0;
        for (Task t : tasks.findByCourseIdAndStatusNot(course.getId(), TaskStatus.OBSOLETE)) {
            if (templateScope != null && !templateScope.contains(t.getTemplateId())) {
                continue;
            }
            PlannedTask p = planned.remove(new Key(t.getTemplateId(), t.getCycleNo()));
            if (t.isTodo()) {
                if (p == null) {
                    t.obsolete(now);
                    obsoleted++;
                } else if (t.replan(p, now)) {
                    updated++;
                }
            } else if (t.flagIfOutdated(p, now)) {
                flagged++;
            }
        }

        // 남은 계산 결과 = 아직 없는 할 일
        List<Task> created = new ArrayList<>();
        for (PlannedTask p : planned.values()) {
            created.add(Task.create(course.getId(), p));
        }
        tasks.saveAll(created);
        return new SyncResult(created.size(), updated, obsoleted, flagged);
    }

    private TaskPlanner planner() {
        return new TaskPlanner(new BusinessDayCalculator(holidayService.holidays()));
    }

    private record Key(long templateId, int cycleNo) {
    }
}
