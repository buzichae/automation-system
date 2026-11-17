package com.rocket.portal.security;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserStatus;

import java.util.Collection;

/**
 * 가입 승인과 역할 부여 판정. DB·Spring 의존 없는 순수 클래스 (가입 승인 API 가 쓴다).
 * <p>
 * 질의응답 12번 (11월 5일 보완):
 * <pre>
 * 관리자                 모든 역할·모든 조직 단위 (리더 위는 관리자. 전체 범위 리더는 없음)
 * 조직 단위 리더          담당자·리더 역할, 자기 조직 단위 안에서만
 *                        - 리더 역할은 자기 조직 단위 범위(ORG_UNIT)로만
 *                        - 승인·역할 부여 대상의 소속도 자기 조직 단위만
 * 영역 리더              불가
 * 담당자·역할 없음        불가
 * 관리자 역할 주기        관리자만
 * 리더 역할의 범위        조직 단위(ORG_UNIT) 또는 영역(AREA)만. 전체(ALL)는 관리자 역할에만
 * </pre>
 * 거부 코드 (06-admin-users-master.md): 아예 권한이 없는 사람은 403 FORBIDDEN,
 * 리더가 범위 밖을 요청하면 403 OUT_OF_SCOPE, 리더가 관리자 역할을 주거나 빼면 403 ROLE_NOT_ALLOWED
 */
public final class RolePolicy {

    private RolePolicy() {
    }

    /**
     * 과정 담당 배정을 바꿀 수 있는지 (05-admin-courses.md PATCH, 질의응답 13번). 아니면 403.
     * <pre>
     * 관리자        모든 과정·영역
     * 조직 단위 리더 자기 조직 단위 과정의 모든 영역
     * 영역 리더      모든 조직 과정의 자기 영역만 (16번 범위 표에서 「확인」까지 되는 범위)
     * </pre>
     * 「자기 범위 과정」은 16번 확인 범위. 폐쇄된(전체 공개) 조직 과정은 관리자만 바꾼다 (운영 측 답변 11/16: 그대로)
     *
     * @param areaIds 이번 요청에서 바꾸려는 영역들
     */
    public static void requireCanAssign(CurrentUser user, Long courseOrgUnitId, Collection<Long> areaIds) {
        if (user.isAdmin()) {
            return;
        }
        if (!user.isLeader()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "변경 권한이 없습니다.");
        }
        if (courseOrgUnitId != null && user.leaderOrgUnitIds().contains(courseOrgUnitId)) {
            return;
        }
        if (!user.leaderAreaIds().isEmpty() && user.leaderAreaIds().containsAll(areaIds)) {
            return;
        }
        throw new BusinessException(ErrorCode.OUT_OF_SCOPE);
    }

    /** 관리자 전용 기능 (템플릿·과정 관리 등). 아니면 403 FORBIDDEN */
    public static void requireAdmin(CurrentUser user) {
        if (!user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    /** 승인·역할 부여 화면을 쓸 수 있는 사람인지 (관리자, 조직 단위 리더). 아니면 403 FORBIDDEN */
    public static void requireApprover(CurrentUser user) {
        requireApproverRole(user);
    }

    /**
     * 사용자 목록에서 볼 수 있는 상태 (GET /api/admin/users).
     * 관리자는 모든 상태, 조직 단위 리더는 승인 대기만 (명세서). 승인 대기는 아직 소속이 없어서 리더 범위로 나누지 않는다.
     *
     * @param requested 요청한 상태 (null = 전체)
     * @return 실제로 거를 상태 (null = 전체). 리더는 항상 PENDING
     */
    public static UserStatus requireCanListUsers(CurrentUser viewer, UserStatus requested) {
        requireApproverRole(viewer);
        if (viewer.isAdmin()) {
            return requested;
        }
        if (requested != null && requested != UserStatus.PENDING) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "승인 대기 목록만 볼 수 있습니다.");
        }
        return UserStatus.PENDING;
    }

    /** 신규 가입자를 이 조직 단위 소속으로 승인할 수 있는지 */
    public static void requireCanApprove(CurrentUser approver, Long targetOrgUnitId) {
        requireApproverRole(approver);
        if (approver.isAdmin()) {
            return;
        }
        if (targetOrgUnitId == null || !approver.leaderOrgUnitIds().contains(targetOrgUnitId)) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, "자기 조직 단위 소속으로만 승인할 수 있습니다.");
        }
    }

    /**
     * 이 사용자의 역할 줄을 before → after 로 통째로 바꿀 수 있는지 (PUT /api/admin/users/{id}/roles).
     * <p>
     * - 대상의 소속이 내 범위여야 한다 (리더는 자기 조직 단위 소속만)
     * - 새로 생기는 줄과 없어지는 줄 모두 「내가 줄 수 있는 역할」이어야 한다
     *   → 리더는 관리자 역할이나 다른 조직 단위 리더 역할을 빼앗을 수도 없다
     * - 그대로 남는 줄은 판정하지 않는다
     * 질의응답 12번(11월 5일 보완)이 명세서(관리자 전용)보다 우선한다 → 조직 단위 리더도 자기 조직 단위 안에서 쓸 수 있다.
     * 역할을 빼는 것도 주는 것과 같은 범위로 본다.
     */
    public static void requireCanReplaceRoles(CurrentUser granter, Long targetOrgUnitId,
                                              Collection<RoleGrant> before,
                                              Collection<RoleGrant> after) {
        requireCanManage(granter, targetOrgUnitId);
        for (RoleGrant added : after) {
            if (!before.contains(added)) {
                requireCanGrant(granter, targetOrgUnitId, added.role(), added.scopeType(), added.scopeValue());
            }
        }
        for (RoleGrant removed : before) {
            if (!after.contains(removed)) {
                requireCanGrant(granter, targetOrgUnitId, removed.role(), removed.scopeType(), removed.scopeValue());
            }
        }
    }

    /** 이미 가입한 사용자(이 조직 단위 소속)를 관리할 수 있는지 */
    private static void requireCanManage(CurrentUser granter, Long targetOrgUnitId) {
        requireApproverRole(granter);
        if (!granter.isAdmin()
                && (targetOrgUnitId == null || !granter.leaderOrgUnitIds().contains(targetOrgUnitId))) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, "자기 조직 단위 소속 사용자만 관리할 수 있습니다.");
        }
    }

    /**
     * 이 조직 단위 소속 사용자에게 이 역할을 줄 수 있는지.
     *
     * @param targetOrgUnitId 역할을 받을 사람의 소속 조직 단위
     * @param scopeType       줄 역할의 범위 유형 (담당자는 null)
     * @param scopeValue      조직 단위 ID 또는 영역 ID (ALL·담당자는 null)
     */
    public static void requireCanGrant(CurrentUser granter, Long targetOrgUnitId,
                                       Role role, ScopeType scopeType, Long scopeValue) {
        if (role == Role.ADMIN) {
            requireApproverRole(granter);
            if (!granter.isAdmin()) {
                throw new BusinessException(ErrorCode.ROLE_NOT_ALLOWED);   // 12번: 리더는 담당자·리더 역할까지만
            }
            return;
        }
        if (role == Role.LEADER && (scopeType == null || scopeType == ScopeType.ALL || scopeValue == null)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "리더 역할은 조직 단위나 영역 범위로만 줄 수 있습니다.");
        }
        requireApproverRole(granter);
        if (granter.isAdmin()) {
            return;
        }
        // 여기부터 조직 단위 리더
        if (targetOrgUnitId == null || !granter.leaderOrgUnitIds().contains(targetOrgUnitId)) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, "자기 조직 단위 소속 사용자에게만 역할을 줄 수 있습니다.");
        }
        if (role == Role.LEADER
                && (scopeType != ScopeType.ORG_UNIT || !granter.leaderOrgUnitIds().contains(scopeValue))) {
            throw new BusinessException(ErrorCode.OUT_OF_SCOPE, "자기 조직 단위의 리더 역할만 줄 수 있습니다.");
        }
    }

    /**
     * 승인·역할 부여를 할 수 있는 사람: 관리자, 조직 단위 리더.
     * 질의응답 12번의 「상위 역할이나 관리자가 처리」는 관리자를 뜻한다 (리더 위는 관리자).
     * 영역 리더는 가입 승인·역할 부여 불가 (운영 측 답변 11/16: 그대로).
     */
    private static void requireApproverRole(CurrentUser user) {
        if (!user.isAdmin() && user.leaderOrgUnitIds().isEmpty()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
