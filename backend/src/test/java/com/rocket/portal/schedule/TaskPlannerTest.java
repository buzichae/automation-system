package com.rocket.portal.schedule;

import com.rocket.portal.course.entity.LengthType;
import com.rocket.portal.template.entity.BaseDateType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.rocket.portal.schedule.CommonSetHolidays.CHRISTMAS;
import static com.rocket.portal.schedule.CommonSetHolidays.SUBSTITUTE_GAECHEONJEOL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * 할 일 생성: 기준일 선택, 길이 구분별 오프셋, 월 주기 반복, 상시 업무.
 * 공휴일은 공통 테스트 세트 R/M 의 5일만 주입한다.
 */
class TaskPlannerTest {

    private static final long AREA_1 = 1L;

    private final TaskPlanner planner = new TaskPlanner(new BusinessDayCalculator(CommonSetHolidays.HOLIDAYS));

    // 장기 과정: 2026-10-12(월) ~ 2027-04-09, 양 끝 포함 180일
    private static final LocalDate LONG_START = LocalDate.of(2026, 10, 12);
    private static final LocalDate LONG_END = LocalDate.of(2027, 4, 9);
    // 단기 과정: 2026-10-20(화) ~ 2026-12-24(목)
    private static final LocalDate SHORT_START = LocalDate.of(2026, 10, 20);
    private static final LocalDate SHORT_END = LocalDate.of(2026, 12, 24);

    private static TemplateRule rule(long id, BaseDateType base, Integer offset, Map<LengthType, Integer> byLength) {
        return new TemplateRule(id, AREA_1, base, false, offset, byLength);
    }

    @Test
    @DisplayName("장기 과정은 offset_long 을 쓴다: 시작일 10/12 - 7 → 10/05 대체공휴일 → 10/02 (R03 과 같은 계산)")
    void longCourseUsesLongOffset() {
        List<PlannedTask> tasks = planner.plan(LONG_START, LONG_END,
                List.of(rule(1, BaseDateType.START_DATE, -3, Map.of(LengthType.LONG, -7, LengthType.SHORT, -1))));

        PlannedTask t = tasks.getFirst();
        assertThat(t.baseDate()).isEqualTo(LONG_START);
        assertThat(t.offsetDays()).isEqualTo(-7);
        assertThat(t.calculatedDate()).isEqualTo(LocalDate.of(2026, 10, 5));
        assertThat(t.dueDate()).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(t.shiftReason()).isEqualTo(SUBSTITUTE_GAECHEONJEOL);
        assertThat(t.cycleNo()).isZero();
        assertThat(t.cycleStartDate()).isNull();
        assertThat(t.cycleEndDate()).isNull();
    }

    @Test
    @DisplayName("길이 구분별 값이 없으면 기본 offset: 단기 과정 시작일 10/20 - 3 → 10/17 토요일 → 10/16 (R02 와 같은 계산)")
    void fallsBackToDefaultOffset() {
        List<PlannedTask> tasks = planner.plan(SHORT_START, SHORT_END,
                List.of(rule(1, BaseDateType.START_DATE, -3, Map.of(LengthType.LONG, -7))));

        PlannedTask t = tasks.getFirst();
        assertThat(t.offsetDays()).isEqualTo(-3);
        assertThat(t.dueDate()).isEqualTo(LocalDate.of(2026, 10, 16));
        assertThat(t.shiftReason()).isEqualTo("토요일");
    }

    @Test
    @DisplayName("종료일 기준: 12/24 + 1 → 12/25 성탄절 → 12/24 (R08 과 같은 계산)")
    void endDateBase() {
        PlannedTask t = planner.plan(SHORT_START, SHORT_END, List.of(rule(1, BaseDateType.END_DATE, 1, null))).getFirst();

        assertThat(t.baseDate()).isEqualTo(SHORT_END);
        assertThat(t.calculatedDate()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(t.dueDate()).isEqualTo(LocalDate.of(2026, 12, 24));
        assertThat(t.shiftReason()).isEqualTo(CHRISTMAS);
    }

    @Test
    @DisplayName("월주기종료일 기준은 주기마다 하나씩, cycle_no 1부터, 기준일은 당기지 않은 주기 종료일")
    void monthlyCycleTaskPerCycle() {
        List<PlannedTask> tasks = planner.plan(SHORT_START, SHORT_END,
                List.of(rule(1, BaseDateType.MONTHLY_CYCLE_END, 0, null)));

        // 주기: 10/20~11/19, 11/20~12/19(토), 12/20~12/24(과정 종료일까지)
        assertThat(tasks)
                .extracting(PlannedTask::cycleNo, PlannedTask::cycleStartDate, PlannedTask::cycleEndDate,
                        PlannedTask::baseDate, PlannedTask::dueDate, PlannedTask::shiftReason)
                .containsExactly(
                        tuple(1, LocalDate.of(2026, 10, 20), LocalDate.of(2026, 11, 19),
                                LocalDate.of(2026, 11, 19), LocalDate.of(2026, 11, 19), null),
                        tuple(2, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 12, 19),
                                LocalDate.of(2026, 12, 19), LocalDate.of(2026, 12, 18), "토요일"),
                        tuple(3, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 24),
                                LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 24), null));
    }

    @Test
    @DisplayName("월 주기 할 일도 과정 길이에 맞는 오프셋을 쓴다")
    void monthlyCycleUsesLengthOffset() {
        List<PlannedTask> tasks = planner.plan(SHORT_START, SHORT_END,
                List.of(rule(1, BaseDateType.MONTHLY_CYCLE_END, 0, Map.of(LengthType.SHORT, 5))));

        assertThat(tasks).extracting(PlannedTask::offsetDays).containsOnly(5);
        // 1주기 11/19 + 5 → 11/24(화)
        assertThat(tasks.getFirst().dueDate()).isEqualTo(LocalDate.of(2026, 11, 24));
    }

    @Test
    @DisplayName("상시 업무는 과정별 1개, 마감 관련 값 모두 null, 확인 대상 아님")
    void alwaysTask() {
        List<PlannedTask> tasks = planner.plan(LONG_START, LONG_END,
                List.of(new TemplateRule(9, AREA_1, BaseDateType.ALWAYS, false, null, null)));

        assertThat(tasks).hasSize(1);
        PlannedTask t = tasks.getFirst();
        assertThat(t.always()).isTrue();
        assertThat(t.cycleNo()).isZero();
        assertThat(t.baseDate()).isNull();
        assertThat(t.offsetDays()).isNull();
        assertThat(t.calculatedDate()).isNull();
        assertThat(t.dueDate()).isNull();
        assertThat(t.shiftReason()).isNull();
        assertThat(t.cycleStartDate()).isNull();
        assertThat(t.cycleEndDate()).isNull();
    }

    @Test
    @DisplayName("영역·리더 확인 여부는 템플릿 값 그대로, 영역이 없는 템플릿도 할 일을 만든다")
    void copiesTemplateValues() {
        List<PlannedTask> tasks = planner.plan(SHORT_START, SHORT_END, List.of(
                new TemplateRule(1, 3L, BaseDateType.START_DATE, true, 0, null),
                new TemplateRule(2, null, BaseDateType.END_DATE, false, 0, null)));

        assertThat(tasks)
                .extracting(PlannedTask::templateId, PlannedTask::areaId, PlannedTask::requiresLeaderCheck, PlannedTask::always)
                .containsExactly(tuple(1L, 3L, true, false), tuple(2L, null, false, false));
    }

    @Test
    @DisplayName("템플릿 순서대로 만들고, 템플릿이 없으면 빈 목록")
    void keepsTemplateOrder() {
        List<PlannedTask> tasks = planner.plan(SHORT_START, SHORT_END, List.of(
                rule(3, BaseDateType.END_DATE, 0, null),
                rule(1, BaseDateType.MONTHLY_CYCLE_END, 0, null),
                rule(2, BaseDateType.ALWAYS, null, null)));

        assertThat(tasks).extracting(PlannedTask::templateId).containsExactly(3L, 1L, 1L, 1L, 2L);
        assertThat(planner.plan(SHORT_START, SHORT_END, List.of())).isEmpty();
    }

    @Test
    @DisplayName("상시가 아닌데 쓸 수 있는 오프셋이 없으면 오류")
    void missingOffset() {
        assertThatThrownBy(() -> planner.plan(SHORT_START, SHORT_END,
                List.of(rule(7, BaseDateType.START_DATE, null, Map.of(LengthType.LONG, -7)))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("템플릿 7");
    }

    @Test
    @DisplayName("종료일이 시작일보다 빠르면 오류")
    void invalidPeriod() {
        assertThatThrownBy(() -> planner.plan(SHORT_END, SHORT_START, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("기준일 종류가 없으면 오류")
    void nullBaseDateType() {
        assertThatThrownBy(() -> new TemplateRule(1, null, null, false, 0, null))
                .isInstanceOf(NullPointerException.class);
    }
}
