package com.rocket.portal.security;

import com.rocket.portal.security.TaskActionPolicy.OwnerFacts;
import com.rocket.portal.security.TaskActionPolicy.Permissions;
import com.rocket.portal.security.TaskActionPolicy.TaskFacts;
import com.rocket.portal.security.TaskScopePolicy.Access;
import com.rocket.portal.task.entity.TaskStatus;
import com.rocket.portal.user.entity.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.rocket.portal.security.TestUsers.ORG_1;
import static com.rocket.portal.security.TestUsers.admin;
import static com.rocket.portal.security.TestUsers.assignee;
import static com.rocket.portal.security.TestUsers.orgLeader;
import static com.rocket.portal.security.TestUsers.user;
import static org.assertj.core.api.Assertions.assertThat;

/** 할 일 처리 권한 (질의응답 20·21·22번) */
class TaskActionPolicyTest {

    private static final CurrentUser ADMIN = user(null, admin());
    private static final CurrentUser LEADER = user(ORG_1, orgLeader(ORG_1));
    private static final CurrentUser ASSIGNEE = user(ORG_1, assignee());

    private static final TaskFacts TODO = new TaskFacts(TaskStatus.TODO, false, true, false, null, null);
    private static final TaskFacts DONE_BY_ASSIGNEE = new TaskFacts(TaskStatus.DONE, false, true, false, Role.ASSIGNEE, null);
    private static final TaskFacts REVIEWED_BY_LEADER =
            new TaskFacts(TaskStatus.DONE, false, true, true, Role.ASSIGNEE, Role.LEADER);
    private static final TaskFacts ALWAYS = new TaskFacts(TaskStatus.TODO, true, false, false, null, null);

    @ParameterizedTest(name = "완료 {0}, 확인 {1} → 취소는 {2}")
    @CsvSource(nullValues = "없음", value = {
            "ASSIGNEE, 없음,  LEADER",
            "ASSIGNEE, LEADER, ADMIN",    // 리더가 확인했으면 관리자만
            "LEADER,   없음,  ADMIN",     // 리더가 대신 한 완료
            "ADMIN,    없음,  ADMIN",     // 관리자의 처리는 관리자
            "ASSIGNEE, ADMIN, ADMIN",
            "없음,     없음,  ADMIN"      // 완료 기록이 없으면 가장 엄격하게
    })
    @DisplayName("완료 취소는 처리한 사람보다 한 단계 위 (22번)")
    void requiredRoleToCancel(Role complete, Role review, Role expected) {
        assertThat(TaskActionPolicy.requiredRoleToCancel(complete, review)).isEqualTo(expected);
    }

    @Test
    @DisplayName("담당자: 자기 할 일만 완료. 보기만 되는 할 일은 완료 불가")
    void assigneePermissions() {
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, true, TODO))
                .isEqualTo(new Permissions(true, false, false, false, false));
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, false, TODO))
                .isEqualTo(new Permissions(false, false, false, false, false));
        // 완료한 뒤에는 담당자가 취소할 수 없다
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, true, DONE_BY_ASSIGNEE))
                .isEqualTo(new Permissions(false, false, false, false, false));
    }

    @Test
    @DisplayName("리더: 확인 범위면 대신 완료·확인·담당자 완료 취소. 리더 확인 뒤에는 취소 불가")
    void leaderPermissions() {
        assertThat(TaskActionPolicy.canComplete(Access.REVIEW, false, TODO)).isTrue();
        assertThat(TaskActionPolicy.permissions(LEADER, Access.REVIEW, false, DONE_BY_ASSIGNEE))
                .isEqualTo(new Permissions(false, true, true, false, false));
        assertThat(TaskActionPolicy.permissions(LEADER, Access.REVIEW, false, REVIEWED_BY_LEADER))
                .isEqualTo(new Permissions(false, false, false, false, false));
        // 보기만 되는 범위 (같은 조직의 다른 영역)
        assertThat(TaskActionPolicy.permissions(LEADER, Access.VIEW, false, DONE_BY_ASSIGNEE))
                .isEqualTo(new Permissions(false, false, false, false, false));
    }

    @Test
    @DisplayName("공통 업무 맡기 (운영 측 답변 11/16): 담당자는 비었을 때 맡기·본인만 취소, 확인 범위 리더는 취소·지정")
    void commonTaskOwner() {
        OwnerFacts free = new OwnerFacts(true, null, true);
        OwnerFacts mine = new OwnerFacts(true, 100L, true);
        OwnerFacts others = new OwnerFacts(true, 7L, true);

        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, true, TODO, free))
                .isEqualTo(new Permissions(true, false, false, false, false, true, false, false));
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, true, TODO, mine))
                .isEqualTo(new Permissions(true, false, false, false, false, false, true, false));
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, false, TODO, others))
                .isEqualTo(new Permissions(false, false, false, false, false, false, false, false));
        // 과정 담당자가 아닌 리더는 맡지 않고 지정·취소만
        assertThat(TaskActionPolicy.permissions(LEADER, Access.REVIEW, false, TODO, new OwnerFacts(true, 7L, false)))
                .isEqualTo(new Permissions(true, false, false, false, false, false, true, true));
        // 보기만 되는 리더는 지정 불가
        assertThat(TaskActionPolicy.canAssignOwner(Access.VIEW, TODO, free)).isFalse();
        // 완료된 할 일 · 영역 있는 할 일은 맡기 대상 아님
        assertThat(TaskActionPolicy.permissions(ADMIN, Access.REVIEW, false, DONE_BY_ASSIGNEE, mine))
                .isEqualTo(new Permissions(false, true, true, false, false));
        assertThat(TaskActionPolicy.canAssignOwner(Access.REVIEW, TODO, OwnerFacts.NONE)).isFalse();
    }

    @Test
    @DisplayName("관리자: 리더 확인까지 취소, 확인만 취소도 가능")
    void adminPermissions() {
        assertThat(TaskActionPolicy.permissions(ADMIN, Access.REVIEW, false, REVIEWED_BY_LEADER))
                .isEqualTo(new Permissions(false, true, false, true, false));
    }

    @Test
    @DisplayName("상시 업무: 완료·취소·확인 없이 메모만")
    void alwaysPermissions() {
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, true, ALWAYS))
                .isEqualTo(new Permissions(false, false, false, false, true));
        assertThat(TaskActionPolicy.permissions(ASSIGNEE, Access.VIEW, false, ALWAYS).canMemo()).isFalse();
    }

    @Test
    @DisplayName("확인 필요 해결 (23번): 완료 + 확인 필요 + 확인 범위의 리더·관리자만. 담당자·보기만 되는 리더는 불가")
    void resolveAttention() {
        TaskFacts flagged = new TaskFacts(TaskStatus.DONE, false, true, true, Role.ASSIGNEE, Role.LEADER, true);
        assertThat(TaskActionPolicy.permissions(LEADER, Access.REVIEW, false, flagged).canResolveAttention()).isTrue();
        assertThat(TaskActionPolicy.permissions(ADMIN, Access.REVIEW, false, flagged).canResolveAttention()).isTrue();
        assertThat(TaskActionPolicy.canResolveAttention(Access.VIEW, flagged)).isFalse();     // 담당자·보기만 되는 리더
        assertThat(TaskActionPolicy.canResolveAttention(Access.NONE, flagged)).isFalse();
        // 확인 필요가 아니면 불가
        assertThat(TaskActionPolicy.canResolveAttention(Access.REVIEW, REVIEWED_BY_LEADER)).isFalse();
        // 다른 권한은 그대로 (확인 필요여도 리더 확인된 완료의 취소는 관리자만)
        assertThat(TaskActionPolicy.permissions(LEADER, Access.REVIEW, false, flagged))
                .isEqualTo(new Permissions(false, false, false, false, false, false, false, false, true));
    }

    @Test
    @DisplayName("기록에 남길 역할: 이 할 일의 담당자면 담당자, 아니면 리더·관리자로서 대신 처리")
    void actingRole() {
        CurrentUser leaderAndAssignee = user(ORG_1, orgLeader(ORG_1), assignee());
        assertThat(TaskActionPolicy.actingRole(leaderAndAssignee, true)).isEqualTo(Role.ASSIGNEE);
        assertThat(TaskActionPolicy.actingRole(leaderAndAssignee, false)).isEqualTo(Role.LEADER);
        assertThat(TaskActionPolicy.actingRole(ADMIN, false)).isEqualTo(Role.ADMIN);
    }
}
