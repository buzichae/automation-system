package com.rocket.portal.task.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.common.time.ClockConfig;
import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.entity.CourseAreaManager;
import com.rocket.portal.course.repository.CourseAreaManagerRepository;
import com.rocket.portal.course.repository.CourseRepository;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.TaskActionPolicy;
import com.rocket.portal.security.TaskActionPolicy.TaskFacts;
import com.rocket.portal.security.TaskScopePolicy;
import com.rocket.portal.security.TaskScopePolicy.Access;
import com.rocket.portal.task.dto.TaskDetailResponse;
import com.rocket.portal.task.dto.TaskDetailResponse.LinkedDocument;
import com.rocket.portal.task.dto.TaskDetailResponse.Log;
import com.rocket.portal.task.dto.TaskDetailResponse.Person;
import com.rocket.portal.task.entity.CompletionAction;
import com.rocket.portal.task.entity.CompletionLog;
import com.rocket.portal.task.entity.Task;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.task.repository.CompletionLogRepository;
import com.rocket.portal.task.repository.TaskRepository;
import com.rocket.portal.template.entity.BaseDateType;
import com.rocket.portal.template.entity.TaskTemplate;
import com.rocket.portal.template.repository.TaskTemplateRepository;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 할 일 상세 (02-tasks.md GET /api/tasks/{id}). 처리 API 도 처리 뒤 이 상세를 돌려준다.
 * <pre>
 * 없는 할 일 · OBSOLETE · 보관된 과정의 할 일 → 404
 * 볼 수 없는 할 일                         → 403 OUT_OF_SCOPE
 * </pre>
 */
@Service
@RequiredArgsConstructor
public class TaskQueryService {

    static final String NOT_FOUND_MESSAGE = "할 일을 찾을 수 없습니다.";
    static final String OUT_OF_SCOPE_MESSAGE = "담당 범위 밖의 할 일입니다.";

    private final TaskRepository tasks;
    private final CourseRepository courses;
    private final TaskTemplateRepository templates;
    private final AreaRepository areas;
    private final OrgUnitRepository orgUnits;
    private final AppUserRepository users;
    private final CourseAreaManagerRepository managers;
    private final CompletionLogRepository logs;
    private final TaskAssignment assignment;
    private final TaskStatusService statusService;
    private final JdbcClient jdbc;

    /** 처리 판정에 필요한 것을 한 번에 읽은 결과. logs 는 최신부터 */
    public record TaskContext(Task task, Course course, TaskTemplate template, Access access, boolean assignedHere,
                              List<CompletionLog> logs) {

        public boolean always() {
            return template.getBaseDateType() == BaseDateType.ALWAYS;
        }

        public TaskFacts facts() {
            boolean done = task.getStatus() == TaskStatus.DONE;
            boolean reviewed = task.getReviewedAt() != null;
            return new TaskFacts(task.getStatus(), always(), task.isRequiresLeaderCheck(), reviewed,
                    done ? lastRole(CompletionAction.COMPLETE) : null,
                    reviewed ? lastRole(CompletionAction.REVIEW) : null);
        }

        private Role lastRole(CompletionAction action) {
            return logs.stream().filter(l -> l.getAction() == action).findFirst()
                    .map(CompletionLog::getActorRole).orElse(null);
        }
    }

    @Transactional(readOnly = true)
    public TaskDetailResponse detail(CurrentUser user, long id) {
        return toResponse(user, load(user, id));
    }

    /** 할 일을 읽고 볼 수 있는지 확인한다 (없으면 404, 못 보면 403) */
    @Transactional(readOnly = true)
    public TaskContext load(CurrentUser user, long id) {
        Task task = tasks.findById(id)
                .filter(t -> t.getStatus() != TaskStatus.OBSOLETE)
                .orElseThrow(TaskQueryService::notFound);
        Course course = courses.findById(task.getCourseId())
                .filter(c -> !c.isDeleted())
                .orElseThrow(TaskQueryService::notFound);
        TaskTemplate template = templates.findById(task.getTemplateId()).orElseThrow(TaskQueryService::notFound);

        OrgUnit org = course.getOrgUnitId() == null ? null : orgUnits.findById(course.getOrgUnitId()).orElse(null);
        boolean courseAssignee = assignment.isCourseAssignee(course.getId(), user.id());
        Access access = TaskScopePolicy.access(user, new TaskScopePolicy.TaskLocation(
                course.getOrgUnitId(), org != null && org.isPublicOrg(), task.getAreaId(), courseAssignee));
        if (!access.canView()) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, OUT_OF_SCOPE_MESSAGE);
        }
        boolean assignedHere = courseAssignee && assignment.isAssigned(task.getId(), user.id());
        return new TaskContext(task, course, template, access, assignedHere,
                logs.findByTaskIdOrderByActedAtDescIdDesc(task.getId()));
    }

    @Transactional(readOnly = true)
    public TaskDetailResponse toResponse(CurrentUser user, TaskContext ctx) {
        Task task = ctx.task();
        Course course = ctx.course();
        TaskTemplate template = ctx.template();

        List<CourseAreaManager> assignees = managers.findByCourseIdOrderById(course.getId()).stream()
                .filter(m -> task.getAreaId() == null || m.getAreaId().equals(task.getAreaId()))
                .toList();
        Set<Long> userIds = new HashSet<>();
        assignees.stream().map(CourseAreaManager::getUserId).filter(Objects::nonNull).forEach(userIds::add);
        for (CompletionLog l : ctx.logs()) {
            userIds.add(l.getActorId());
            if (l.getOnBehalfOfId() != null) {
                userIds.add(l.getOnBehalfOfId());
            }
        }
        Map<Long, AppUser> people = users.findAllById(userIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));

        // 같은 사람이 여러 영역 담당이면 한 번만 (영역 없는 할 일)
        Map<String, Person> assigneePeople = new LinkedHashMap<>();
        for (CourseAreaManager m : assignees) {
            AppUser u = m.getUserId() == null ? null : people.get(m.getUserId());
            assigneePeople.putIfAbsent(m.getEmail(), new Person(m.getEmail(), u == null ? null : u.getName()));
        }

        boolean reviewed = task.getReviewedAt() != null;
        return new TaskDetailResponse(
                task.getId(),
                course.getId(),
                course.getExternalKey(),
                course.getName(),
                template.getTemplateKey(),
                template.getName(),
                template.getStage(),
                task.getAreaId() == null ? null : areas.findById(task.getAreaId()).map(Area::getName).orElse(null),
                template.getTags() == null ? List.of() : List.copyOf(template.getTags()),   // 태그 없는 템플릿은 NULL
                task.getCycleNo(),
                task.getBaseDate(),
                task.getOffsetDays(),
                task.getCalculatedDate(),
                task.getDueDate(),
                task.getShiftReason(),
                statusService.calculator().status(task.getStatus(), ctx.always(), task.getDueDate(),
                        task.isRequiresLeaderCheck(), reviewed),
                task.isRequiresLeaderCheck(),
                task.getStatus() == TaskStatus.DONE,
                reviewed,
                task.isNeedsAttention(),
                List.copyOf(assigneePeople.values()),
                template.getPerformer(),
                template.getSystemName(),
                linkedDocument(template.getDocumentId()),
                ctx.logs().stream().map(l -> new Log(l.getId(), l.getAction(), person(people, l.getActorId()),
                        l.getActorRole(), person(people, l.getOnBehalfOfId()), kst(l.getActedAt()), l.getMemo())).toList(),
                TaskActionPolicy.permissions(user, ctx.access(), ctx.assignedHere(), ctx.facts()));
    }

    private static Person person(Map<Long, AppUser> people, Long userId) {
        AppUser u = userId == null ? null : people.get(userId);
        return u == null ? null : new Person(u.getEmail(), u.getName());
    }

    private LinkedDocument linkedDocument(Long documentId) {
        if (documentId == null) {
            return null;
        }
        return jdbc.sql("SELECT id, title FROM document WHERE id = :id").param("id", documentId)
                .query((rs, n) -> new LinkedDocument(rs.getLong("id"), rs.getString("title")))
                .optional().orElse(null);
    }

    private static OffsetDateTime kst(OffsetDateTime t) {
        return t == null ? null : t.atZoneSameInstant(ClockConfig.KST).toOffsetDateTime();
    }

    static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, NOT_FOUND_MESSAGE);
    }
}
