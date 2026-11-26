package com.rocket.portal.schedule;

import com.rocket.portal.course.entity.LengthType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 과정 일정 + 템플릿 → 만들어질 할 일 목록. DB·Spring 의존 없는 순수 클래스.
 *
 * <pre>
 * 시작일·종료일 기준   과정마다 1개 (cycle_no 0)
 * 월주기종료일 기준    월 주기마다 1개 (cycle_no 1부터), 기준일 = 그 주기의 종료일(당기지 않음, M05)
 * 상시                과정마다 1개 (cycle_no 0), 마감 관련 값 모두 null
 * 오프셋              과정 길이 구분(LONG/SHORT)에 맞는 값, 없으면 기본값
 * </pre>
 * <p>
 * - 담당자가 없는 영역의 템플릿도 할 일을 만든다 (미배정 상태로 보이게)
 * - 과정 등록 API, CSV 가져오기, 일정 변경 재계산, 예시 데이터 넣기가 모두 이 계산을 쓴다
 * - 어떤 템플릿을 넘길지(사업 일치, 사용 중인 것만)는 호출하는 쪽 책임
 */
public final class TaskPlanner {

    private final BusinessDayCalculator calculator;

    public TaskPlanner(BusinessDayCalculator calculator) {
        this.calculator = Objects.requireNonNull(calculator, "영업일 계산기가 없습니다");
    }

    public List<PlannedTask> plan(LocalDate courseStart, LocalDate courseEnd, List<TemplateRule> templates) {
        // 길이 구분은 서버가 계산한다 (CSV length_type 무시). 종료일이 시작일보다 빠르면 여기서 오류
        LengthType lengthType = LengthTypeCalculator.of(courseStart, courseEnd);
        List<MonthlyCycle> cycles = null;   // 월 주기 템플릿이 있을 때만 한 번 계산

        List<PlannedTask> planned = new ArrayList<>();
        for (TemplateRule t : templates) {
            switch (t.baseDateType()) {
                case ALWAYS -> planned.add(new PlannedTask(t.templateId(), t.areaId(), 0,
                        null, null, null, null, null, null, null, t.requiresLeaderCheck()));
                case START_DATE -> planned.add(dated(t, 0, null, courseStart, t.offsetFor(lengthType)));
                case END_DATE -> planned.add(dated(t, 0, null, courseEnd, t.offsetFor(lengthType)));
                case MONTHLY_CYCLE_END -> {
                    if (cycles == null) {
                        cycles = MonthlyCycleCalculator.cycles(courseStart, courseEnd);
                    }
                    int offset = t.offsetFor(lengthType);
                    for (MonthlyCycle cycle : cycles) {
                        planned.add(dated(t, cycle.cycleNo(), cycle, cycle.endDate(), offset));
                    }
                }
            }
        }
        return planned;
    }

    private PlannedTask dated(TemplateRule t, int cycleNo, MonthlyCycle cycle, LocalDate baseDate, int offset) {
        DueDate due = calculator.calculate(baseDate, offset);
        return new PlannedTask(t.templateId(), t.areaId(), cycleNo,
                cycle == null ? null : cycle.startDate(),
                cycle == null ? null : cycle.endDate(),
                baseDate, offset, due.calculatedDate(), due.dueDate(), due.shiftReason(),
                t.requiresLeaderCheck());
    }
}
