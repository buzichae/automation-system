package com.rocket.portal.security;

import com.rocket.portal.security.TaskScopePolicy.Access;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.user.entity.Role;

/**
 * 할 일 처리 권한 (02-tasks.md, 질의응답 10·15·16·20·21·22번). 순수 클래스.
 * 보기·확인 범위는 {@link TaskScopePolicy}, 담당자 여부는 TaskAssignment 가 정하고 여기서는 둘을 합친다.
 * <pre>
 * 완료       미완료 · 상시 아님 · (이 할 일의 담당자 또는 확인 범위의 리더·관리자)
 * 완료 취소   완료 · 상시 아님 · 처리한 사람보다 한 단계 위 역할 (22번)
 *            담당자의 완료 → 리더(확인 범위)·관리자 / 리더의 확인·대신 한 완료 → 관리자 / 관리자의 처리 → 관리자
 * 리더 확인   완료 · 확인 필요 · 아직 확인 전 · 확인 범위의 리더·관리자
 * 확인 취소   확인됨 · 관리자 (명세서 제안)
 * 확인 필요 해결  완료 · 확인 필요 · 확인 범위의 리더·관리자 (질의응답 23번: 해결 표시는 16번 확인 범위와 같음, 운영 측 요청)
 * 메모       상시 업무 · (이 할 일의 담당자 또는 확인 범위의 리더·관리자)
 * 공통 업무 맡기 (영역 없는 할 일, 운영 측 답변 11/16) · 미완료(상시 포함)
 *   내가 맡기      맡은 사람이 없음 · 그 과정 담당자
 *   맡기 취소      맡은 사람이 있음 · 맡은 본인 또는 확인 범위의 리더·관리자
 *   맡을 사람 지정  확인 범위의 리더·관리자
 * </pre>
 * 메모는 명세서에 「볼 수 있는 사용자」로 되어 있지만, 운영 측 추가 답변(다른 영역 할 일은 완료·메모 불가)이 우선해
 * 완료와 같은 범위로 둔다. 같은 조직의 다른 영역을 보기만 하는 영역 리더도 메모 불가
 */
public final class TaskActionPolicy {

    /**
     * 판정에 필요한 할 일 상태.
     *
     * @param completeRole 마지막 완료 기록의 역할 (완료 상태가 아니거나 기록이 없으면 null)
     * @param reviewRole   마지막 확인 기록의 역할 (확인 전이면 null)
     * @param needsAttention 완료 기록이 바뀐 템플릿·일정과 맞지 않아 확인 필요인지 (23·26번)
     */
    public record TaskFacts(TaskStatus status, boolean always, boolean requiresLeaderCheck, boolean reviewed,
                            Role completeRole, Role reviewRole, boolean needsAttention) {

        /** 확인 필요가 아닌 할 일 */
        public TaskFacts(TaskStatus status, boolean always, boolean requiresLeaderCheck, boolean reviewed,
                         Role completeRole, Role reviewRole) {
            this(status, always, requiresLeaderCheck, reviewed, completeRole, reviewRole, false);
        }

        boolean done() {
            return status == TaskStatus.DONE;
        }
    }

    /**
     * 공통 업무 맡기 판정에 필요한 것.
     *
     * @param common         영역 없는 할 일인지
     * @param ownerId        맡은 사람 (없으면 null)
     * @param courseAssignee 이 사람이 그 과정의 담당자인지
     */
    public record OwnerFacts(boolean common, Long ownerId, boolean courseAssignee) {

        /** 영역이 있는 할 일 (맡기 대상 아님) */
        public static final OwnerFacts NONE = new OwnerFacts(false, null, false);
    }

    /** 버튼 표시 여부 (상세 응답의 permissions) */
    public record Permissions(boolean canComplete, boolean canCancel, boolean canConfirm,
                              boolean canCancelReview, boolean canMemo,
                              boolean canClaim, boolean canReleaseClaim, boolean canAssignOwner,
                              boolean canResolveAttention) {

        /** 맡기 대상이 아니고 확인 필요도 아닌 할 일 */
        public Permissions(boolean canComplete, boolean canCancel, boolean canConfirm,
                           boolean canCancelReview, boolean canMemo) {
            this(canComplete, canCancel, canConfirm, canCancelReview, canMemo, false, false, false);
        }

        /** 확인 필요가 아닌 할 일 */
        public Permissions(boolean canComplete, boolean canCancel, boolean canConfirm,
                           boolean canCancelReview, boolean canMemo,
                           boolean canClaim, boolean canReleaseClaim, boolean canAssignOwner) {
            this(canComplete, canCancel, canConfirm, canCancelReview, canMemo,
                    canClaim, canReleaseClaim, canAssignOwner, false);
        }
    }

    private TaskActionPolicy() {
    }

    public static Permissions permissions(CurrentUser user, Access access, boolean assignedHere, TaskFacts t) {
        return permissions(user, access, assignedHere, t, OwnerFacts.NONE);
    }

    public static Permissions permissions(CurrentUser user, Access access, boolean assignedHere, TaskFacts t,
                                          OwnerFacts o) {
        return new Permissions(canComplete(access, assignedHere, t), canCancel(user, access, t),
                canConfirm(access, t), canCancelReview(user, t), canMemo(access, assignedHere, t),
                canClaim(access, t, o), canReleaseClaim(user, access, t, o), canAssignOwner(access, t, o),
                canResolveAttention(access, t));
    }

    public static boolean canClaim(Access access, TaskFacts t, OwnerFacts o) {
        return claimable(t, o) && o.ownerId() == null && o.courseAssignee() && access.canView();
    }

    public static boolean canReleaseClaim(CurrentUser user, Access access, TaskFacts t, OwnerFacts o) {
        return claimable(t, o) && o.ownerId() != null && (o.ownerId().equals(user.id()) || access.canReview());
    }

    public static boolean canAssignOwner(Access access, TaskFacts t, OwnerFacts o) {
        return claimable(t, o) && access.canReview();
    }

    private static boolean claimable(TaskFacts t, OwnerFacts o) {
        return o.common() && t.status() == TaskStatus.TODO;
    }

    public static boolean canComplete(Access access, boolean assignedHere, TaskFacts t) {
        return t.status() == TaskStatus.TODO && !t.always() && canAct(access, assignedHere);
    }

    public static boolean canCancel(CurrentUser user, Access access, TaskFacts t) {
        if (!t.done() || t.always()) {
            return false;
        }
        return requiredRoleToCancel(t.completeRole(), t.reviewRole()) == Role.ADMIN ? user.isAdmin() : access.canReview();
    }

    public static boolean canConfirm(Access access, TaskFacts t) {
        return t.done() && !t.always() && t.requiresLeaderCheck() && !t.reviewed() && access.canReview();
    }

    /** 확인 필요 해결: 확인 권한과 같은 범위 (23번 → 16번 표). 영역 리더가 보기만 하는 같은 조직 다른 영역은 불가 */
    public static boolean canResolveAttention(Access access, TaskFacts t) {
        return t.needsAttention() && t.done() && !t.always() && access.canReview();
    }

    public static boolean canCancelReview(CurrentUser user, TaskFacts t) {
        return t.done() && t.reviewed() && user.isAdmin();
    }

    public static boolean canMemo(Access access, boolean assignedHere, TaskFacts t) {
        return t.always() && canAct(access, assignedHere);
    }

    /**
     * 완료를 취소하려면 필요한 역할: 마지막 완료·확인 중 높은 역할의 한 단계 위 (관리자 위는 관리자).
     * 완료 기록이 없으면(예전 데이터 등) 가장 엄격하게 관리자.
     */
    public static Role requiredRoleToCancel(Role completeRole, Role reviewRole) {
        if (completeRole == null) {
            return Role.ADMIN;
        }
        Role highest = reviewRole != null && reviewRole.compareTo(completeRole) > 0 ? reviewRole : completeRole;
        return highest == Role.ASSIGNEE ? Role.LEADER : Role.ADMIN;
    }

    /**
     * 완료·메모 기록에 남길 역할. 이 할 일의 담당자면 담당자로서 처리한 것, 아니면 대신 처리한 리더·관리자.
     * 리더이면서 담당자인 사람이 자기 할 일을 완료하면 담당자의 완료 → 다른 리더가 취소할 수 있다.
     */
    public static Role actingRole(CurrentUser user, boolean assignedHere) {
        if (assignedHere) {
            return Role.ASSIGNEE;
        }
        return user.isAdmin() ? Role.ADMIN : Role.LEADER;
    }

    private static boolean canAct(Access access, boolean assignedHere) {
        return (assignedHere && access.canView()) || access.canReview();
    }
}
