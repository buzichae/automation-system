package com.rocket.portal.security;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;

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
 * 거부 코드: 아예 권한이 없는 사람은 403 FORBIDDEN, 리더가 범위 밖을 요청하면 403 OUT_OF_SCOPE (06-admin-users-master.md)
 */
public final class RolePolicy {

    private RolePolicy() {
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
     * 이 조직 단위 소속 사용자에게 이 역할을 줄 수 있는지.
     *
     * @param targetOrgUnitId 역할을 받을 사람의 소속 조직 단위
     * @param scopeType       줄 역할의 범위 유형 (담당자는 null)
     * @param scopeValue      조직 단위 ID 또는 영역 ID (ALL·담당자는 null)
     */
    public static void requireCanGrant(CurrentUser granter, Long targetOrgUnitId,
                                       Role role, ScopeType scopeType, Long scopeValue) {
        if (role == Role.ADMIN) {
            if (!granter.isAdmin()) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "관리자 역할은 관리자만 줄 수 있습니다.");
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
     * TODO(추후 논의): 영역 리더의 가입 승인·역할 부여 — 임시안대로 불가.
     */
    private static void requireApproverRole(CurrentUser user) {
        if (!user.isAdmin() && user.leaderOrgUnitIds().isEmpty()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
