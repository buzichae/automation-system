package com.rocket.portal.security;

import com.rocket.portal.user.entity.Role;

import java.util.Objects;

/**
 * 할 일 하나를 볼 수 있는지, 리더로서 확인(REVIEW)할 수 있는지. DB·Spring 의존 없는 순수 클래스.
 * 할 일 목록 쿼리의 범위 조건도 이 표와 같아야 한다.
 * <p>
 * 질의응답 16번 (11월 4일 최종), 10·15·17번:
 * <pre>
 * 할 일 (리더 소속: 조직 단위 1)     조직 단위 리더(조직 단위 1)  영역 리더(영역 2)
 * 조직 단위 1의 영역 2              보기·확인                   보기·확인
 * 조직 단위 1의 다른 영역           보기·확인                   보기만
 * 조직 단위 2의 영역 2              안 보임                     보기·확인
 * 조직 단위 2의 다른 영역           안 보임                     안 보임
 * 폐쇄된(전체 공개) 조직            보기·확인                   보기·확인
 * </pre>
 * - 관리자: 모두 보기·확인
 * - 역할이 여러 개면 가장 넓은 결과 (합집합)
 * - 담당자: 맡은 과정만, 폐쇄된 조직 과정은 안 보임 (17번). 그 안에서는 영역별로 (운영 측 추가 답변)
 *   · 내 영역 할 일 → 보기
 *   · 다른 영역 할 일 → 내 영역이 「다른 영역 열람 허용」(Y)이면 보기만, 아니면(N) 안 보임
 *   · 다른 영역 할 일은 완료·메모 불가. 완료·메모 권한은 {@link TaskActionPolicy} 와 TaskAssignment(과정 × 영역 담당자)로 판정
 */
public final class TaskScopePolicy {

    /** 할 일에 대한 접근 수준 (뒤로 갈수록 넓음) */
    public enum Access {
        NONE, VIEW, REVIEW;

        /** 이미 보기 이상이면 그대로, 아니면 보기 */
        Access atLeastView() {
            return this == NONE ? VIEW : this;
        }

        public boolean canView() {
            return this != NONE;
        }

        public boolean canReview() {
            return this == REVIEW;
        }
    }

    /**
     * 판정에 필요한 할 일의 위치.
     *
     * @param orgUnitId   과정의 조직 단위 (없을 수 있음)
     * @param publicOrg   과정의 조직 단위가 전체 공개(폐쇄된 조직)인지
     * @param areaId      할 일의 영역 (없을 수 있음)
     * @param assignedToMe 내가 이 과정의 담당자인지 (course_area_manager)
     */
    public record TaskLocation(Long orgUnitId, boolean publicOrg, Long areaId, boolean assignedToMe) {
    }

    private TaskScopePolicy() {
    }

    public static Access access(CurrentUser user, TaskLocation task) {
        if (user.isAdmin()) {
            return Access.REVIEW;
        }
        Access result = Access.NONE;

        if (user.isLeader()) {
            if (task.publicOrg()) {
                result = Access.REVIEW;                                       // 10·15번: 폐쇄된 조직은 모든 리더가 확인까지
            }
            if (task.orgUnitId() != null && user.leaderOrgUnitIds().contains(task.orgUnitId())) {
                result = Access.REVIEW;                                       // 조직 단위 리더: 자기 조직의 모든 영역
            }
            if (!user.leaderAreaIds().isEmpty()) {
                if (task.areaId() != null && user.leaderAreaIds().contains(task.areaId())) {
                    result = Access.REVIEW;                                   // 영역 리더: 모든 조직의 자기 영역
                } else if (task.orgUnitId() != null && Objects.equals(task.orgUnitId(), user.orgUnitId())) {
                    result = result.atLeastView();                         // 같은 조직의 다른 영역은 보기만
                }
            }
        }

        if (user.hasRole(Role.ASSIGNEE) && task.assignedToMe() && !task.publicOrg()   // 17번: 폐쇄된 조직은 담당자에게 안 보임
                && (isMyArea(user, task) || user.canViewOtherAreas())) {
            result = result.atLeastView();
        }
        return result;
    }

    /**
     * 할 일이 내 영역 업무인지. 담당자는 내 영역 할 일만 완료·메모할 수 있다.
     * 영역이 없는 할 일(task.area_id NULL)은 과정 공통 업무로 보고 맡은 담당자 모두의 영역으로 둔다 (보기 기준).
     * 누가 완료·메모하는지는 맡은 사람(task.owner_id)까지 보는 TaskAssignment 가 정한다 (운영 측 답변 11/16)
     */
    public static boolean isMyArea(CurrentUser user, TaskLocation task) {
        return task.areaId() == null || user.areaIds().contains(task.areaId());
    }
}
