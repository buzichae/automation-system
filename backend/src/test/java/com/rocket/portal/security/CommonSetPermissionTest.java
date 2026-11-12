package com.rocket.portal.security;

import com.rocket.portal.security.TaskScopePolicy.Access;
import com.rocket.portal.security.TaskScopePolicy.TaskLocation;
import com.rocket.portal.user.entity.Role;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static com.rocket.portal.security.TestUsers.AREA_1;
import static com.rocket.portal.security.TestUsers.AREA_2;
import static com.rocket.portal.security.TestUsers.ORG_1;
import static com.rocket.portal.security.TestUsers.ORG_2;
import static com.rocket.portal.security.TestUsers.ORG_CLOSED;
import static com.rocket.portal.security.TestUsers.areaLeader;
import static com.rocket.portal.security.TestUsers.orgLeader;
import static com.rocket.portal.security.TestUsers.user;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 측 공통 테스트 세트 P01~P05 (권한). 기대값은 세트 그대로 두고 구현을 맞춘다.
 * <p>
 * 여기서는 권한 판정({@link TaskScopePolicy}) 단위로 확인한다. 「거부」는 볼 수 없음(NONE) 또는 확인 불가(VIEW 이하).
 * P01·P02 의 할 일·확인 API 테스트는 TaskApiTest.CommonSet (거부 = 403, CLAUDE.md 임시안).
 * P01 의 「요약」(과정 상세 GET /api/courses/{id}) API 테스트는 TaskApiTest.CourseRead
 */
class CommonSetPermissionTest {

    private static TaskLocation task(long orgUnitId, long areaId) {
        return new TaskLocation(orgUnitId, orgUnitId == ORG_CLOSED, areaId, false);
    }

    @Test
    @DisplayName("P01 조직 단위 1 리더가 조직 단위 2 과정의 할 일 보기·확인 → 거부 (전체 공개 조직이면 허용)")
    void p01() {
        CurrentUser org1Leader = user(ORG_1, orgLeader(ORG_1));

        for (long area : new long[]{AREA_1, AREA_2}) {
            Access access = TaskScopePolicy.access(org1Leader, task(ORG_2, area));
            assertThat(access.canView()).as("조직 단위 2 영역 %d 보기", area).isFalse();
            assertThat(access.canReview()).as("조직 단위 2 영역 %d 확인", area).isFalse();
        }
        // 예외: 폐쇄된(전체 공개) 조직은 모든 리더가 확인까지 (질의응답 10·15번)
        assertThat(TaskScopePolicy.access(org1Leader, task(ORG_CLOSED, AREA_1)).canReview()).isTrue();
    }

    @Test
    @DisplayName("P02 영역 2 범위 리더가 영역 1 할 일을 확인 처리 → 거부 (같은 조직이면 보기만)")
    void p02() {
        CurrentUser area2Leader = user(ORG_1, areaLeader(AREA_2));

        assertThat(TaskScopePolicy.access(area2Leader, task(ORG_1, AREA_1)))
                .as("같은 조직의 영역 1 → 보기만 (16번)").isEqualTo(Access.VIEW);
        assertThat(TaskScopePolicy.access(area2Leader, task(ORG_2, AREA_1)))
                .as("다른 조직의 영역 1 → 안 보임").isEqualTo(Access.NONE);
        assertThat(TaskScopePolicy.access(area2Leader, task(ORG_2, AREA_2)).canReview())
                .as("자기 영역은 조직을 넘어 확인 가능").isTrue();
    }

    @Test
    @DisplayName("P03 열람 전용 계정이 완료 API 호출 → 해당 없음 (열람 전용 역할을 만들지 않음)")
    void p03() {
        assertThat(Arrays.stream(Role.values()).map(Role::name))
                .containsExactlyInAnyOrder("ASSIGNEE", "LEADER", "ADMIN");
        // CSV 의 「열람 전용」은 역할 없음 → 아무 할 일도 못 본다
        assertThat(TaskScopePolicy.access(user(ORG_1), task(ORG_1, AREA_1))).isEqualTo(Access.NONE);
    }

    @Test
    @Disabled("연동 API(서비스 토큰) 미구현 — api_client 발급·폐기와 Bearer 필터를 만들 때 활성화")
    @DisplayName("P04 폐기한 서비스 토큰으로 요약 API 호출 → 401")
    void p04() {
    }

    @Test
    @Disabled("연동 API(서비스 토큰) 미구현 — Bearer 필터를 만들 때 활성화 (토큰으로 일반 API 거부)")
    @DisplayName("P05 서비스 토큰으로 완료 API(일반 API) 호출 → 거부")
    void p05() {
    }
}
