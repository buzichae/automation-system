package com.rocket.portal.task.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.TaskActionPolicy;
import com.rocket.portal.task.dto.TaskDetailResponse;
import com.rocket.portal.task.entity.CompletionAction;
import com.rocket.portal.task.entity.CompletionLog;
import com.rocket.portal.task.entity.Task;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.task.repository.CompletionLogRepository;
import com.rocket.portal.task.repository.TaskRepository;
import com.rocket.portal.task.service.TaskQueryService.TaskContext;
import com.rocket.portal.user.entity.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * 할 일 처리 (02-tasks.md). 처리마다 completion_log 에 한 줄을 남기고(append only) task 캐시를 바꾼 뒤 상세를 돌려준다.
 * <p>
 * 판정 순서: 없음·못 봄(404·403) → 상시 업무(409) → 상태(409) → 권한(403).
 * 권한 규칙은 {@link TaskActionPolicy}.
 */
@Service
@RequiredArgsConstructor
public class TaskActionService {

    static final String ALWAYS_NOT_ACTIONABLE = "상시 업무는 완료·취소·확인 대상이 아닙니다. 메모를 남겨주세요.";

    private final TaskQueryService query;
    private final TaskRepository tasks;
    private final CompletionLogRepository logs;
    private final TaskAssignment assignment;
    private final TaskGenerationService generation;
    private final Clock clock;

    /**
     * 완료 (질의응답 11·18·20번). 같은 영역에 담당자가 여럿이어도 한 명만 완료하면 완료.
     * 리더·관리자가 대신 하면 onBehalfOf 에 원 담당자를 남긴다. 두 사람이 동시에 완료하면 하나만 성공하고 나머지는 409.
     */
    @Transactional
    public TaskDetailResponse complete(CurrentUser user, long id, String memo) {
        TaskContext ctx = query.load(user, id);
        Task task = ctx.task();
        if (ctx.always()) {
            throw new BusinessException(ErrorCode.TASK_ALWAYS_OPEN);
        }
        if (task.getStatus() == TaskStatus.DONE) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_DONE);
        }
        if (!TaskActionPolicy.canComplete(ctx.access(), ctx.assignedHere(), ctx.facts())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "완료 권한이 없습니다.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        Role role = TaskActionPolicy.actingRole(user, ctx.assignedHere());
        Long onBehalfOf = role == Role.ASSIGNEE ? null : assignment.firstAssigneeId(task.getCourseId(), task.getAreaId());
        task.complete(user.id(), now);
        saveOrConflict(task, ErrorCode.TASK_ALREADY_DONE);
        logs.save(CompletionLog.of(task.getId(), CompletionAction.COMPLETE, user.id(), role, onBehalfOf, now, memo));
        return respond(user, ctx);
    }

    /**
     * 완료 취소 (22번, C02). 처리한 사람보다 한 단계 위만. 리더 확인도 함께 풀리고, 마감은 지금 일정으로 다시 계산한다.
     * 원래 기록은 지우지 않고 취소 기록을 더한다.
     */
    @Transactional
    public TaskDetailResponse cancel(CurrentUser user, long id) {
        TaskContext ctx = query.load(user, id);
        Task task = ctx.task();
        if (ctx.always()) {
            throw new BusinessException(ErrorCode.TASK_ALWAYS_OPEN, ALWAYS_NOT_ACTIONABLE);
        }
        if (task.getStatus() != TaskStatus.DONE) {
            throw new BusinessException(ErrorCode.TASK_NOT_DONE);
        }
        if (!TaskActionPolicy.canCancel(user, ctx.access(), ctx.facts())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "취소 권한이 없습니다.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        task.cancelCompletion(generation.currentPlan(ctx.course(), ctx.template(), task.getCycleNo()), now);
        saveOrConflict(task, ErrorCode.TASK_NOT_DONE);
        logs.save(CompletionLog.of(task.getId(), CompletionAction.CANCEL, user.id(),
                TaskActionPolicy.actingRole(user, false), null, now, null));
        return respond(user, ctx);
    }

    /** 바로 반영해 동시 처리를 여기서 잡는다 (먼저 끝난 쪽이 이김) */
    private void saveOrConflict(Task task, ErrorCode onConflict) {
        try {
            tasks.saveAndFlush(task);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new BusinessException(onConflict);
        }
    }

    /** 처리 뒤 상세. 기록은 방금 남긴 것까지 다시 읽는다 */
    private TaskDetailResponse respond(CurrentUser user, TaskContext before) {
        TaskContext after = new TaskContext(before.task(), before.course(), before.template(), before.access(),
                before.assignedHere(), logs.findByTaskIdOrderByActedAtDescIdDesc(before.task().getId()));
        return query.toResponse(user, after);
    }
}
