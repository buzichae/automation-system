package com.rocket.portal.security;

import com.rocket.portal.security.TaskScopePolicy.Access;
import com.rocket.portal.security.TaskScopePolicy.TaskLocation;
import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.ScopeType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.rocket.portal.security.TestUsers.AREA_1;
import static com.rocket.portal.security.TestUsers.AREA_2;
import static com.rocket.portal.security.TestUsers.AREA_3;
import static com.rocket.portal.security.TestUsers.ORG_1;
import static com.rocket.portal.security.TestUsers.ORG_2;
import static com.rocket.portal.security.TestUsers.ORG_CLOSED;
import static com.rocket.portal.security.TestUsers.admin;
import static com.rocket.portal.security.TestUsers.areaLeader;
import static com.rocket.portal.security.TestUsers.assignee;
import static com.rocket.portal.security.TestUsers.orgLeader;
import static com.rocket.portal.security.TestUsers.user;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 질의응답 16번(11월 4일 최종) 표 그대로. 리더 소속은 조직 단위 1, 영역 리더는 영역 2.
 */
class TaskScopePolicyTest {

    private static TaskLocation task(long orgUnitId, long areaId) {
        return new TaskLocation(orgUnitId, orgUnitId == ORG_CLOSED, areaId, false);
    }

    @ParameterizedTest(name = "질의응답 16번: 조직 단위 {0}의 영역 {1} → 조직 단위 리더 {2}, 영역 리더 {3}")
    @CsvSource({
            // 조직, 영역, 조직 단위 리더, 영역 리더
            "1, 2, REVIEW, REVIEW",   // 조직 단위 1의 영역 2
            "1, 1, REVIEW, VIEW",     // 조직 단위 1의 다른 영역 → 영역 리더는 보기만
            "1, 3, REVIEW, VIEW",
            "2, 2, NONE,   REVIEW",   // 조직 단위 2의 영역 2 → 영역 리더는 조직을 넘어 확인
            "2, 1, NONE,   NONE",     // 조직 단위 2의 다른 영역
            "4, 1, REVIEW, REVIEW",   // 폐쇄된 조직 (10·15번)
    })
    void leaderScopeTable(long orgUnitId, long areaId, Access orgLeaderAccess, Access areaLeaderAccess) {
        CurrentUser orgUnitLeader = user(ORG_1, orgLeader(ORG_1));
        CurrentUser areaLeader = user(ORG_1, areaLeader(AREA_2));

        assertThat(TaskScopePolicy.access(orgUnitLeader, task(orgUnitId, areaId))).as("조직 단위 리더").isEqualTo(orgLeaderAccess);
        assertThat(TaskScopePolicy.access(areaLeader, task(orgUnitId, areaId))).as("영역 리더").isEqualTo(areaLeaderAccess);
    }

    @Test
    @DisplayName("두 역할을 함께 가지면 범위를 합친다 (lead01: 조직 단위 1 리더 + 영역 2 리더)")
    void combinedLeader() {
        CurrentUser lead01 = user(ORG_1, orgLeader(ORG_1), areaLeader(AREA_2));

        assertThat(TaskScopePolicy.access(lead01, task(ORG_1, AREA_1))).isEqualTo(Access.REVIEW);
        assertThat(TaskScopePolicy.access(lead01, task(ORG_2, AREA_2))).isEqualTo(Access.REVIEW);
        assertThat(TaskScopePolicy.access(lead01, task(ORG_2, AREA_3))).isEqualTo(Access.NONE);
    }

    @Test
    @DisplayName("관리자는 모두 확인. 전체(ALL) 범위 리더 데이터가 있더라도 관리자처럼 보지 않는다")
    void adminOnlySeesAll() {
        assertThat(TaskScopePolicy.access(user(null, admin()), task(ORG_2, AREA_3))).isEqualTo(Access.REVIEW);
        CurrentUser allScope = user(ORG_1, new RoleGrant(Role.LEADER, ScopeType.ALL, null));
        assertThat(TaskScopePolicy.access(allScope, task(ORG_2, AREA_3))).isEqualTo(Access.NONE);
    }

    @Test
    @DisplayName("소속 조직이 없는 영역 리더는 다른 영역을 보지 못한다")
    void areaLeaderWithoutOrgUnit() {
        CurrentUser areaLeader = user(null, areaLeader(AREA_2));

        assertThat(TaskScopePolicy.access(areaLeader, task(ORG_1, AREA_1))).isEqualTo(Access.NONE);
        assertThat(TaskScopePolicy.access(areaLeader, task(ORG_1, AREA_2))).isEqualTo(Access.REVIEW);
    }

    @Test
    @DisplayName("담당자는 배정된 과정만 보고, 확인은 못 하며, 폐쇄된 조직 과정은 안 보인다 (17번)")
    void assignee_() {
        CurrentUser assignee = user(ORG_1, assignee());

        assertThat(TaskScopePolicy.access(assignee, new TaskLocation(ORG_1, false, AREA_1, true))).isEqualTo(Access.VIEW);
        assertThat(TaskScopePolicy.access(assignee, new TaskLocation(ORG_1, false, AREA_1, false))).isEqualTo(Access.NONE);
        assertThat(TaskScopePolicy.access(assignee, new TaskLocation(ORG_CLOSED, true, AREA_1, true))).isEqualTo(Access.NONE);
    }

    @Test
    @DisplayName("역할이 없는 사용자(열람 전용 등)는 아무것도 못 본다")
    void noRole() {
        assertThat(TaskScopePolicy.access(user(ORG_1), new TaskLocation(ORG_1, false, AREA_1, true))).isEqualTo(Access.NONE);
    }

    @Test
    @DisplayName("Access 도우미")
    void accessHelpers() {
        assertThat(Access.NONE.canView()).isFalse();
        assertThat(Access.VIEW.canView()).isTrue();
        assertThat(Access.VIEW.canReview()).isFalse();
        assertThat(Access.REVIEW.canReview()).isTrue();
    }
}
