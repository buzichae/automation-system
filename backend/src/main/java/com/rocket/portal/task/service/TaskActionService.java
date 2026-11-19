package com.rocket.portal.task.service;

import com.rocket.portal.common.audit.AuditAction;
import com.rocket.portal.common.audit.AuditLogger;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.TaskActionPolicy;
import com.rocket.portal.task.dto.BulkReviewResponse;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 할 일 처리 (02-tasks.md). 처리마다 completion_log 에 한 줄을 남기고(append only) task 캐시를 바꾼 뒤 상세를 돌려준다.
 * 같은 트랜잭션에서 감사 로그(TASK_COMPLETE 등)도 한 줄 남긴다 (CLAUDE.md 「감사 로그 대상 동작」, 08 감사 로그 조회).
 * <p>
 * 판정 순서: 없음·못 봄(404·403) → 상시 업무(409) → 상태(409) → 권한(403).
 * 권한 규칙은 {@link TaskActionPolicy}.
 */
@Service
@RequiredArgsConstructor
public class TaskActionService {

    static final String ALWAYS_NOT_ACTIONABLE = "상시 업무는 완료·취소·확인 대상이 아닙니다. 메모를 남겨주세요.";
    private static final String AUDIT_TARGET = "TASK";

    private final TaskQueryService query;
    private final TaskRepository tasks;
    private final CompletionLogRepository logs;
    private final TaskAssignment assignment;
    private final TaskGenerationService generation;
    private final TransactionTemplate transaction;
    private final AuditLogger audit;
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
        Long onBehalfOf = role == Role.ASSIGNEE ? null
                : assignment.firstAssigneeId(task.getCourseId(), task.getAreaId(), task.getOwnerId());
        task.complete(user.id(), now);
        saveOrConflict(task, ErrorCode.TASK_ALREADY_DONE);
        record(CompletionLog.of(task.getId(), CompletionAction.COMPLETE, user.id(), role, onBehalfOf, now, memo));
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
        record(CompletionLog.of(task.getId(), CompletionAction.CANCEL, user.id(),
                TaskActionPolicy.actingRole(user, false), null, now, null));
        return respond(user, ctx);
    }

    /**
     * 리더 확인 (질의응답 10·15·16·21번). 확인 범위의 리더·관리자만. 폐쇄된 조직의 과정은 모든 리더.
     * 완료 상태는 바뀌지 않고 확인 기록만 더한다.
     */
    @Transactional
    public TaskDetailResponse review(CurrentUser user, long id) {
        TaskContext ctx = reviewOne(user, id);
        return respond(user, ctx);
    }

    /**
     * 리더 확인 일괄 (명세서 제안). 할 일마다 따로 처리해 일부가 실패해도 성공한 건은 반영한다.
     * 실패 코드는 단건 확인과 같다. 같은 ID 를 여러 번 보내면 한 번만 처리한다.
     */
    public BulkReviewResponse reviewAll(CurrentUser user, List<Long> taskIds) {
        if (!user.isLeader() && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "확인 권한이 없습니다.");
        }
        List<Long> succeeded = new ArrayList<>();
        List<BulkReviewResponse.Failure> failed = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(taskIds)) {
            try {
                transaction.executeWithoutResult(status -> reviewOne(user, id));
                succeeded.add(id);
            } catch (BusinessException e) {
                failed.add(new BulkReviewResponse.Failure(id, e.getErrorCode()));
            }
        }
        return new BulkReviewResponse(succeeded, failed);
    }

    /** 리더 확인 취소 (명세서 제안, 21·22번). 관리자만. 완료는 그대로 두고 다시 확인 대기가 된다 */
    @Transactional
    public TaskDetailResponse cancelReview(CurrentUser user, long id) {
        TaskContext ctx = query.load(user, id);
        Task task = ctx.task();
        if (task.getReviewedAt() == null) {
            throw new BusinessException(ErrorCode.TASK_NOT_CONFIRMED);
        }
        if (!TaskActionPolicy.canCancelReview(user, ctx.facts())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "확인 취소 권한이 없습니다.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        task.cancelReview(now);
        saveOrConflict(task, ErrorCode.TASK_NOT_CONFIRMED);
        record(CompletionLog.of(task.getId(), CompletionAction.REVIEW_CANCEL, user.id(),
                TaskActionPolicy.actingRole(user, false), null, now, null));
        return respond(user, ctx);
    }

    /**
     * 확인 필요 해결 표시 (질의응답 23·26번, 운영 측 요청 「해결했다」 버튼). 확인 범위의 리더·관리자만 (23번 → 16번 표).
     * 완료 기록·리더 확인·마감은 그대로 두고 표시만 끈 뒤 ATTENTION_RESOLVE 기록을 남긴다.
     * 표시가 꺼지면 하루 1회 알림의 확인 필요 단계에서도 빠진다 (AlertTaskReader 는 needs_attention 인 것만 읽음).
     * 판정 순서: 없음·못 봄(404·403) → 상시 업무(409) → 확인 필요 아님(409) → 권한(403)
     */
    @Transactional
    public TaskDetailResponse resolveAttention(CurrentUser user, long id, String memo) {
        TaskContext ctx = query.load(user, id);
        Task task = ctx.task();
        if (ctx.always()) {
            throw new BusinessException(ErrorCode.TASK_ALWAYS_OPEN, ALWAYS_NOT_ACTIONABLE);
        }
        if (!task.isNeedsAttention()) {
            throw new BusinessException(ErrorCode.TASK_NOT_NEEDS_ATTENTION);
        }
        if (!TaskActionPolicy.canResolveAttention(ctx.access(), ctx.facts())) {
            if (!user.isLeader() && !user.isAdmin()) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "확인 필요 해결 권한이 없습니다.");
            }
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, TaskQueryService.OUT_OF_SCOPE_MESSAGE);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        task.resolveAttention(now);
        saveOrConflict(task, ErrorCode.TASK_NOT_NEEDS_ATTENTION);
        String note = memo == null || memo.isBlank() ? null : memo.strip();
        record(CompletionLog.of(task.getId(), CompletionAction.ATTENTION_RESOLVE, user.id(),
                TaskActionPolicy.actingRole(user, false), null, now, note));
        return respond(user, ctx);
    }

    /**
     * 상시 업무 메모 (24번, 추가 답변). 상태는 바뀌지 않고 MEMO 기록만 쌓인다.
     * 권한은 완료와 같은 범위 (운영 측 추가 답변: 다른 영역 할 일은 메모 불가).
     */
    @Transactional
    public TaskDetailResponse memo(CurrentUser user, long id, String memo) {
        TaskContext ctx = query.load(user, id);
        if (!ctx.always()) {
            throw new BusinessException(ErrorCode.TASK_NOT_ALWAYS);
        }
        if (!TaskActionPolicy.canMemo(ctx.access(), ctx.assignedHere(), ctx.facts())) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, TaskQueryService.OUT_OF_SCOPE_MESSAGE);
        }
        record(CompletionLog.of(ctx.task().getId(), CompletionAction.MEMO, user.id(),
                TaskActionPolicy.actingRole(user, ctx.assignedHere()), null, OffsetDateTime.now(clock), memo.strip()));
        return respond(user, ctx);
    }

    private TaskContext reviewOne(CurrentUser user, long id) {
        TaskContext ctx = query.load(user, id);
        Task task = ctx.task();
        if (ctx.always()) {
            throw new BusinessException(ErrorCode.TASK_ALWAYS_OPEN, ALWAYS_NOT_ACTIONABLE);
        }
        if (task.getStatus() != TaskStatus.DONE || !task.isRequiresLeaderCheck() || task.getReviewedAt() != null) {
            throw new BusinessException(ErrorCode.TASK_NOT_CONFIRMABLE);
        }
        if (!TaskActionPolicy.canConfirm(ctx.access(), ctx.facts())) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, TaskQueryService.OUT_OF_SCOPE_MESSAGE);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        task.review(user.id(), now);
        saveOrConflict(task, ErrorCode.TASK_NOT_CONFIRMABLE);
        record(CompletionLog.of(task.getId(), CompletionAction.REVIEW, user.id(),
                TaskActionPolicy.actingRole(user, false), null, now, null));
        return ctx;
    }

    /**
     * 처리 기록 한 줄 + 감사 로그 한 줄. 메모 내용은 처리 기록에만 두고 감사 로그엔 메모가 있었는지만 남긴다.
     */
    private void record(CompletionLog log) {
        CompletionLog saved = logs.save(log);
        AuditAction action = switch (saved.getAction()) {
            case COMPLETE -> AuditAction.TASK_COMPLETE;
            case CANCEL -> AuditAction.TASK_CANCEL;
            case REVIEW -> AuditAction.TASK_REVIEW;
            case REVIEW_CANCEL -> AuditAction.TASK_REVIEW_CANCEL;
            case MEMO -> AuditAction.TASK_MEMO;
            case ATTENTION_RESOLVE -> AuditAction.TASK_ATTENTION_RESOLVE;
        };
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("completionLogId", saved.getId());
        changes.put("actorRole", saved.getActorRole().name());
        changes.put("onBehalfOfId", saved.getOnBehalfOfId());
        changes.put("withMemo", saved.getMemo() != null && !saved.getMemo().isBlank());
        audit.log(action, AUDIT_TARGET, saved.getTaskId(), saved.getActorId(), changes);
    }

    // ------------------------------------------------------------------ 공통 업무 맡기 (운영 측 답변 11/16)

    /**
     * 내가 맡기. 영역 없는 미완료 할 일 · 맡은 사람이 없음 · 그 과정 담당자. 이미 내가 맡았으면 그대로 200.
     * 다른 사람이 먼저 맡았으면(동시에 눌렀을 때 포함) 409 TASK_ALREADY_CLAIMED
     */
    @Transactional
    public TaskDetailResponse claim(CurrentUser user, long id) {
        TaskContext ctx = ownerTarget(user, id);
        Long owner = ctx.task().getOwnerId();
        if (owner != null && owner.equals(user.id())) {
            return query.toResponse(user, ctx);
        }
        if (owner != null) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_CLAIMED);
        }
        if (!TaskActionPolicy.canClaim(ctx.access(), ctx.facts(), ctx.ownerFacts())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "이 과정의 담당자만 맡을 수 있습니다.");
        }
        return changeOwner(user, ctx, user.id(), "CLAIM");
    }

    /** 맡기 취소. 맡은 본인 또는 확인 범위의 리더·관리자. 맡은 사람이 없으면 그대로 200 */
    @Transactional
    public TaskDetailResponse releaseClaim(CurrentUser user, long id) {
        TaskContext ctx = ownerTarget(user, id);
        if (ctx.task().getOwnerId() == null) {
            return query.toResponse(user, ctx);
        }
        if (!TaskActionPolicy.canReleaseClaim(user, ctx.access(), ctx.facts(), ctx.ownerFacts())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "맡은 사람이나 리더·관리자만 취소할 수 있습니다.");
        }
        return changeOwner(user, ctx, null, "RELEASE");
    }

    /**
     * 맡을 사람 지정 (확인 범위의 리더·관리자). email 이 비면 비움.
     * 그 과정 담당자(활성 사용자)가 아니면 422 OWNER_NOT_ASSIGNEE
     */
    @Transactional
    public TaskDetailResponse assignOwner(CurrentUser user, long id, String email) {
        TaskContext ctx = ownerTarget(user, id);
        if (!TaskActionPolicy.canAssignOwner(ctx.access(), ctx.facts(), ctx.ownerFacts())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "맡을 사람 지정 권한이 없습니다.");
        }
        Long ownerId = null;
        if (email != null && !email.isBlank()) {
            ownerId = assignment.activeCourseAssigneeId(ctx.course().getId(), email.strip());
            if (ownerId == null) {
                throw new BusinessException(ErrorCode.OWNER_NOT_ASSIGNEE);
            }
        }
        if (java.util.Objects.equals(ownerId, ctx.task().getOwnerId())) {
            return query.toResponse(user, ctx);
        }
        return changeOwner(user, ctx, ownerId, "ASSIGN");
    }

    /** 맡기 대상인지: 없음·못 봄(404·403) → 영역 있음(409) → 완료됨(409) */
    private TaskContext ownerTarget(CurrentUser user, long id) {
        TaskContext ctx = query.load(user, id);
        if (ctx.task().getAreaId() != null) {
            throw new BusinessException(ErrorCode.TASK_NOT_COMMON);
        }
        if (ctx.task().getStatus() != TaskStatus.TODO) {
            throw new BusinessException(ErrorCode.TASK_ALREADY_DONE);
        }
        return ctx;
    }

    private TaskDetailResponse changeOwner(CurrentUser user, TaskContext ctx, Long ownerId, String via) {
        Task task = ctx.task();
        Long before = task.getOwnerId();
        task.changeOwner(ownerId, OffsetDateTime.now(clock));
        saveOrConflict(task, ErrorCode.TASK_ALREADY_CLAIMED);
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("before", before);
        changes.put("after", ownerId);
        changes.put("via", via);
        audit.log(AuditAction.TASK_OWNER_CHANGE, AUDIT_TARGET, task.getId(), user.id(), changes);
        return query.toResponse(user, query.load(user, task.getId()));   // 맡은 사람이 바뀌면 담당 판정도 바뀜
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
                before.assignedHere(), before.courseAssignee(), logs.findByTaskIdOrderByActedAtDescIdDesc(before.task().getId()));
        return query.toResponse(user, after);
    }
}
