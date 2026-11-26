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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * 완료(DONE)                       → 기록은 그대로. 어긋나면 needs_attention
 *                                    템플릿 변경: 새 계산과 값이 하나라도 다르면 (23번)
 *                                    일정 변경: 월 주기 기간이 달라지거나 없어지면만 (26번, C01)
 * </pre>
 * 쓰는 곳: 예시 데이터 넣기·과정 등록(처음 만들기), 템플릿 등록·수정, 과정 일정 변경·미리보기, 쉬는 날 추가·삭제(마감만)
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
     * @param flagged   어긋나 새로 확인 필요가 된 완료 할 일
     * @param keptDone  그대로 둔 완료 할 일 (확인 필요가 된 것 포함)
     */
    public record SyncResult(int created, int updated, int obsoleted, int flagged, int keptDone) {

        public static final SyncResult EMPTY = new SyncResult(0, 0, 0, 0, 0);

        /** 다시 계산된 미완료 할 일 수 (만들기·바꾸기·OBSOLETE) */
        public int recalculated() {
            return created + updated + obsoleted;
        }

        SyncResult plus(SyncResult o) {
            return new SyncResult(created + o.created, updated + o.updated, obsoleted + o.obsoleted,
                    flagged + o.flagged, keptDone + o.keptDone);
        }
    }

    /**
     * 일정 변경 미리보기 한 줄.
     *
     * @param taskId        새로 생길 할 일이면 null
     * @param templateId    템플릿 (이름은 부르는 쪽에서)
     * @param beforeDueDate 지금 마감 (새로 생길 할 일이면 null)
     * @param afterDueDate  바뀐 뒤 마감 (필요 없어질 할 일이면 null)
     * @param change        UPDATE / CREATE / OBSOLETE
     */
    public record PreviewItem(Long taskId, long templateId, int cycleNo, LocalDate beforeDueDate,
                              LocalDate afterDueDate, String change) {
    }

    public record SchedulePreview(List<PreviewItem> recalculated, int keptDone, int needsAttention) {
    }

    /** 완료 할 일을 언제 확인 필요로 볼지 */
    private enum FlagRule {
        /** 템플릿 변경 (23번): 값이 하나라도 다르면 */
        ANY_CHANGE,
        /** 일정 변경 (26번): 월 주기 기간이 달라지거나 없어지면 */
        CYCLE_CHANGE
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
        return sync(course, activeRules(course), null, FlagRule.ANY_CHANGE, planner(), OffsetDateTime.now(clock))
                .created();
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
            total = total.plus(sync(course, rules, Set.of(template.getId()), FlagRule.ANY_CHANGE, planner, now));
        }
        return total;
    }

    /**
     * 과정 일정이 바뀐 뒤 그 과정의 할 일 전부를 새 일정으로 맞춘다 (26번, C01). 과정의 날짜는 이미 바뀐 상태여야 한다.
     * 미완료는 새 마감(길이 구분이 바뀌면 새 오프셋)으로, 완료는 그대로 두고 주기가 어긋나면 확인 필요.
     */
    @Transactional
    public SyncResult syncSchedule(Course course) {
        return sync(course, activeRules(course), null, FlagRule.CYCLE_CHANGE, planner(), OffsetDateTime.now(clock));
    }

    /** 일정을 바꾸면 어떻게 되는지 계산만 한다. 저장하지 않고, 할 일도 바꾸지 않는다 */
    @Transactional(readOnly = true)
    public SchedulePreview previewSchedule(Course course, LocalDate newStart, LocalDate newEnd) {
        Map<Key, PlannedTask> planned = plan(planner(), newStart, newEnd, activeRules(course));
        List<PreviewItem> items = new ArrayList<>();
        int keptDone = 0, needsAttention = 0;
        for (Task t : tasks.findByCourseIdAndStatusNot(course.getId(), TaskStatus.OBSOLETE)) {
            PlannedTask p = planned.remove(new Key(t.getTemplateId(), t.getCycleNo()));
            if (t.isTodo()) {
                if (p == null) {
                    items.add(new PreviewItem(t.getId(), t.getTemplateId(), t.getCycleNo(), t.getDueDate(), null, "OBSOLETE"));
                } else if (t.planDiffers(p)) {
                    items.add(new PreviewItem(t.getId(), t.getTemplateId(), t.getCycleNo(), t.getDueDate(), p.dueDate(), "UPDATE"));
                }
            } else {
                keptDone++;
                if (!t.isNeedsAttention() && t.cycleDiffers(p)) {
                    needsAttention++;
                }
            }
        }
        for (PlannedTask p : planned.values()) {
            items.add(new PreviewItem(null, p.templateId(), p.cycleNo(), null, p.dueDate(), "CREATE"));
        }
        return new SchedulePreview(items, keptDone, needsAttention);
    }

    /**
     * 쉬는 날(회사 휴무일·공휴일)이 바뀐 뒤 마감을 다시 계산한다 (질의응답 25번). 쉬는 날 표는 이미 바뀐 상태여야 한다.
     * 보관되지 않은 과정의 미완료 할 일 중 <b>아직 마감이 지나지 않은 것</b>만 새 계산 값으로 바꾼다.
     * 완료 할 일, 이미 마감이 지난 할 일, 새 계산에 없는 할 일은 그대로 두고, 새 할 일도 만들지 않는다.
     *
     * @return 마감 등이 바뀐 미완료 할 일 수
     */
    @Transactional
    public int syncHolidays() {
        return holidayChanges(planner(), true);
    }

    /**
     * 쉬는 날이 이렇게 바뀌면 {@link #syncHolidays()}가 바꿀 미완료 할 일 수. 저장하지 않는다.
     *
     * @param holidays 바뀐 뒤의 쉬는 날 전체 (날짜 → 이름)
     */
    @Transactional(readOnly = true)
    public int previewHolidays(Map<LocalDate, String> holidays) {
        return holidayChanges(new TaskPlanner(new BusinessDayCalculator(holidays)), false);
    }

    private int holidayChanges(TaskPlanner planner, boolean apply) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        LocalDate today = LocalDate.now(clock);
        int changed = 0;
        for (Course course : courses.findByDeletedAtIsNullOrderByExternalKey()) {
            List<Task> open = tasks.findByCourseIdAndStatusNot(course.getId(), TaskStatus.OBSOLETE).stream()
                    .filter(Task::isTodo)
                    .filter(t -> t.getDueDate() != null && !t.getDueDate().isBefore(today))
                    .toList();
            if (open.isEmpty()) {
                continue;
            }
            Map<Key, PlannedTask> planned = plan(planner, course.getStartDate(), course.getEndDate(), activeRules(course));
            for (Task t : open) {
                PlannedTask p = planned.get(new Key(t.getTemplateId(), t.getCycleNo()));
                if (p != null && (apply ? t.replan(p, now) : t.planDiffers(p))) {
                    changed++;
                }
            }
        }
        return changed;
    }

    /**
     * 할 일 하나를 지금 일정·템플릿으로 다시 계산한다 (완료 취소 C02). 템플릿이 사용 안 함이거나
     * 그 주기가 지금 일정에 없으면 null.
     */
    @Transactional(readOnly = true)
    public PlannedTask currentPlan(Course course, TaskTemplate template, int cycleNo) {
        if (!template.isActive()) {
            return null;
        }
        return plan(planner(), course.getStartDate(), course.getEndDate(), List.of(template.toRule()))
                .get(new Key(template.getId(), cycleNo));
    }

    /**
     * @param templateScope 이 템플릿들의 할 일만 맞춘다. null 이면 과정의 모든 할 일
     */
    private SyncResult sync(Course course, List<TemplateRule> rules, Set<Long> templateScope, FlagRule flagRule,
                            TaskPlanner planner, OffsetDateTime now) {
        Map<Key, PlannedTask> planned = plan(planner, course.getStartDate(), course.getEndDate(), rules);

        int updated = 0, obsoleted = 0, flagged = 0, keptDone = 0;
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
                continue;
            }
            keptDone++;
            boolean newlyFlagged = flagRule == FlagRule.ANY_CHANGE ? t.flagIfOutdated(p, now) : t.flagIfCycleChanged(p, now);
            if (newlyFlagged) {
                flagged++;
            }
        }

        // 남은 계산 결과 = 아직 없는 할 일
        List<Task> created = new ArrayList<>();
        for (PlannedTask p : planned.values()) {
            created.add(Task.create(course.getId(), p));
        }
        tasks.saveAll(created);
        return new SyncResult(created.size(), updated, obsoleted, flagged, keptDone);
    }

    private static Map<Key, PlannedTask> plan(TaskPlanner planner, LocalDate start, LocalDate end, List<TemplateRule> rules) {
        Map<Key, PlannedTask> planned = new LinkedHashMap<>();
        for (PlannedTask p : planner.plan(start, end, rules)) {
            planned.put(new Key(p.templateId(), p.cycleNo()), p);
        }
        return planned;
    }

    private List<TemplateRule> activeRules(Course course) {
        return templates.findByBusinessIdAndActiveTrueOrderBySortOrderAscIdAsc(course.getBusinessId())
                .stream().map(TaskTemplate::toRule).toList();
    }

    private TaskPlanner planner() {
        return new TaskPlanner(new BusinessDayCalculator(holidayService.holidays()));
    }

    private record Key(long templateId, int cycleNo) {
    }
}
