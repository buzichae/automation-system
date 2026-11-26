package com.rocket.portal.schedule;

import com.rocket.portal.course.entity.LengthType;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 과정 길이 구분(장기/단기) 계산. DB·Spring 의존 없는 순수 클래스.
 *
 * 운영 측 추가 답변: 시작일~종료일 <b>양 끝 포함</b> 일수가 180일 이상이면 LONG, 미만이면 SHORT.
 * - 과정 등록 Body 에 lengthType 이 없고, CSV 의 length_type 열은 있어도 무시한다.
 * - 더미 팩 일부(C-0010~1 등)는 CSV 에 「장기」지만 계산하면 SHORT → 계산값이 맞다.
 * - 템플릿 오프셋 선택(offset_long / offset_short)과 일정 변경 시 재계산에 쓴다.
 */
public final class LengthTypeCalculator {

    /** 이 일수 이상이면 장기 (양 끝 포함) */
    public static final int LONG_THRESHOLD_DAYS = 180;

    private LengthTypeCalculator() {
    }

    public static LengthType of(LocalDate startDate, LocalDate endDate) {
        return days(startDate, endDate) >= LONG_THRESHOLD_DAYS ? LengthType.LONG : LengthType.SHORT;
    }

    /** 양 끝 포함 일수. 시작일과 종료일이 같으면 1일 */
    public static long days(LocalDate startDate, LocalDate endDate) {
        Objects.requireNonNull(startDate, "시작일이 없습니다");
        Objects.requireNonNull(endDate, "종료일이 없습니다");
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("종료일이 시작일보다 빠릅니다: " + startDate + " ~ " + endDate);
        }
        return ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }
}
