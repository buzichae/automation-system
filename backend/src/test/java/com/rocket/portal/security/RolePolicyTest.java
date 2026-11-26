package com.rocket.portal.security;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import com.rocket.portal.user.entity.UserStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.rocket.portal.security.TestUsers.AREA_2;
import static com.rocket.portal.security.TestUsers.ORG_1;
import static com.rocket.portal.security.TestUsers.ORG_2;
import static com.rocket.portal.security.TestUsers.admin;
import static com.rocket.portal.security.TestUsers.areaLeader;
import static com.rocket.portal.security.TestUsers.assignee;
import static com.rocket.portal.security.TestUsers.orgLeader;
import static com.rocket.portal.security.TestUsers.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 질의응답 12번(11월 5일 보완) 표 그대로. 리더 기준은 조직 단위 1 리더.
 */
class RolePolicyTest {

    private final CurrentUser org1Leader = user(ORG_1, orgLeader(ORG_1));

    private static void assertDenied(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(code);
    }

    @Test
    @DisplayName("12번: 조직 단위 1 리더는 조직 단위 1의 리더 역할을 줄 수 있다")
    void grantOwnOrgLeader() {
        assertThatCode(() -> RolePolicy.requireCanGrant(org1Leader, ORG_1, Role.LEADER, ScopeType.ORG_UNIT, ORG_1))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("12번: 조직 단위 1 리더는 조직 단위 2의 리더 역할을 줄 수 없다")
    void grantOtherOrgLeader() {
        assertDenied(() -> RolePolicy.requireCanGrant(org1Leader, ORG_1, Role.LEADER, ScopeType.ORG_UNIT, ORG_2),
                ErrorCode.OUT_OF_SCOPE);
        assertDenied(() -> RolePolicy.requireCanGrant(org1Leader, ORG_2, Role.LEADER, ScopeType.ORG_UNIT, ORG_2),
                ErrorCode.OUT_OF_SCOPE);
    }

    @Test
    @DisplayName("조직 단위 리더는 영역 리더 역할을 줄 수 없다")
    void grantAreaLeader() {
        assertDenied(() -> RolePolicy.requireCanGrant(org1Leader, ORG_1, Role.LEADER, ScopeType.AREA, AREA_2),
                ErrorCode.OUT_OF_SCOPE);
    }

    @Test
    @DisplayName("전체 범위 리더는 없다: 관리자도 리더 역할을 전체(ALL) 범위로는 줄 수 없다 (400)")
    void noAllScopeLeader() {
        for (CurrentUser granter : new CurrentUser[]{org1Leader, user(null, admin())}) {
            assertDenied(() -> RolePolicy.requireCanGrant(granter, ORG_1, Role.LEADER, ScopeType.ALL, null),
                    ErrorCode.VALIDATION_FAILED);
        }
    }

    @Test
    @DisplayName("전체(ALL) 범위 리더 데이터가 있더라도 관리자 권한은 없다")
    void allScopeLeaderIsNotAdmin() {
        CurrentUser allScope = user(ORG_1, new RoleGrant(Role.LEADER, ScopeType.ALL, null));
        assertDenied(() -> RolePolicy.requireCanApprove(allScope, ORG_2), ErrorCode.FORBIDDEN);
        assertDenied(() -> RolePolicy.requireCanGrant(allScope, ORG_1, Role.ADMIN, ScopeType.ALL, null),
                ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("조직 단위 리더는 자기 조직 소속에게만 담당자 역할을 줄 수 있다")
    void grantAssignee() {
        assertThatCode(() -> RolePolicy.requireCanGrant(org1Leader, ORG_1, Role.ASSIGNEE, null, null))
                .doesNotThrowAnyException();
        assertDenied(() -> RolePolicy.requireCanGrant(org1Leader, ORG_2, Role.ASSIGNEE, null, null),
                ErrorCode.OUT_OF_SCOPE);
        assertDenied(() -> RolePolicy.requireCanGrant(org1Leader, null, Role.ASSIGNEE, null, null),
                ErrorCode.OUT_OF_SCOPE);
    }

    @Test
    @DisplayName("12번: 관리자 역할은 관리자만 줄 수 있다 (리더는 403 ROLE_NOT_ALLOWED)")
    void grantAdmin() {
        assertDenied(() -> RolePolicy.requireCanGrant(org1Leader, ORG_1, Role.ADMIN, ScopeType.ALL, null),
                ErrorCode.ROLE_NOT_ALLOWED);
        assertDenied(() -> RolePolicy.requireCanGrant(user(ORG_1, assignee()), ORG_1, Role.ADMIN, ScopeType.ALL, null),
                ErrorCode.FORBIDDEN);
        assertThatCode(() -> RolePolicy.requireCanGrant(user(null, admin()), ORG_2, Role.ADMIN, ScopeType.ALL, null))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("12번: 조직 단위 1 소속으로는 승인 가능, 조직 단위 2 소속으로는 불가")
    void approve() {
        assertThatCode(() -> RolePolicy.requireCanApprove(org1Leader, ORG_1)).doesNotThrowAnyException();
        assertDenied(() -> RolePolicy.requireCanApprove(org1Leader, ORG_2), ErrorCode.OUT_OF_SCOPE);
        assertDenied(() -> RolePolicy.requireCanApprove(org1Leader, null), ErrorCode.OUT_OF_SCOPE);
    }

    @Test
    @DisplayName("12번: 조직 단위가 다르면 상위 역할(관리자)이 처리한다")
    void adminCanDoAnyOrg() {
        CurrentUser admin = user(null, admin());
        assertThatCode(() -> RolePolicy.requireCanApprove(admin, ORG_2)).doesNotThrowAnyException();
        assertThatCode(() -> RolePolicy.requireCanGrant(admin, ORG_2, Role.LEADER, ScopeType.ORG_UNIT, ORG_2))
                .doesNotThrowAnyException();
        assertThatCode(() -> RolePolicy.requireCanGrant(admin, ORG_2, Role.LEADER, ScopeType.AREA, AREA_2))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("담당자·역할 없음·영역 리더는 승인과 역할 부여를 못 한다 (403 FORBIDDEN)")
    void noApproverRole() {
        for (CurrentUser u : new CurrentUser[]{user(ORG_1, assignee()), user(ORG_1), user(ORG_1, areaLeader(AREA_2))}) {
            assertDenied(() -> RolePolicy.requireCanApprove(u, ORG_1), ErrorCode.FORBIDDEN);
            assertDenied(() -> RolePolicy.requireCanGrant(u, ORG_1, Role.ASSIGNEE, null, null), ErrorCode.FORBIDDEN);
        }
    }

    @Test
    @DisplayName("역할 교체: 조직 단위 1 리더는 조직 단위 1 소속 담당자를 조직 단위 1 리더로 바꿀 수 있다")
    void replaceOwnOrg() {
        assertThatCode(() -> RolePolicy.requireCanReplaceRoles(org1Leader, ORG_1,
                List.of(assignee()), List.of(orgLeader(ORG_1)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("역할 교체: 리더는 다른 조직 단위 소속 사용자는 바꿀 수 없다 (바꾸는 줄이 없어도)")
    void replaceOtherOrg() {
        assertDenied(() -> RolePolicy.requireCanReplaceRoles(org1Leader, ORG_2,
                List.of(assignee()), List.of(assignee())), ErrorCode.OUT_OF_SCOPE);
    }

    @Test
    @DisplayName("역할 교체: 리더는 관리자 역할이나 영역 리더 역할을 뺄 수 없다, 그대로 두는 것은 괜찮다")
    void replaceCannotRemoveHigherRoles() {
        assertDenied(() -> RolePolicy.requireCanReplaceRoles(org1Leader, ORG_1,
                List.of(admin()), List.of()), ErrorCode.ROLE_NOT_ALLOWED);
        assertDenied(() -> RolePolicy.requireCanReplaceRoles(org1Leader, ORG_1,
                List.of(areaLeader(AREA_2)), List.of()), ErrorCode.OUT_OF_SCOPE);
        assertThatCode(() -> RolePolicy.requireCanReplaceRoles(org1Leader, ORG_1,
                List.of(areaLeader(AREA_2)), List.of(areaLeader(AREA_2), assignee()))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("사용자 목록: 관리자는 모든 상태, 리더는 승인 대기만, 담당자는 불가")
    void listUsers() {
        assertThat(RolePolicy.requireCanListUsers(user(null, admin()), null)).isNull();
        assertThat(RolePolicy.requireCanListUsers(user(null, admin()), UserStatus.ACTIVE)).isEqualTo(UserStatus.ACTIVE);
        assertThat(RolePolicy.requireCanListUsers(org1Leader, null)).isEqualTo(UserStatus.PENDING);
        assertDenied(() -> RolePolicy.requireCanListUsers(org1Leader, UserStatus.INACTIVE), ErrorCode.FORBIDDEN);
        assertDenied(() -> RolePolicy.requireCanListUsers(user(ORG_1, assignee()), null), ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("역할 교체: 관리자는 어느 조직 단위든 바꿀 수 있다")
    void adminReplacesAnything() {
        assertThatCode(() -> RolePolicy.requireCanReplaceRoles(user(null, admin()), ORG_2,
                List.of(orgLeader(ORG_2)), List.of(admin(), areaLeader(AREA_2)))).doesNotThrowAnyException();
    }
}
