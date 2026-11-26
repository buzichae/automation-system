package com.rocket.portal.common.time;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;

import java.time.LocalDate;

/**
 * 서버가 받는 날짜의 범위: 2000-01-01 ~ 2100-12-31 (공휴일 조회 year 범위와 같음).
 * 화면을 거치지 않고 API 로 잘못된 날짜(예: 9999-12-31)를 보내 할 일이 수만 건 생기거나
 * 공휴일이 없는 해로 마감이 계산되는 것을 막는다. 프론트 날짜 칸의 min·max 도 이 값에 맞춘다 (PR #117 리뷰).
 * <p>
 * 과정 시작·종료일(등록·일정 변경·미리보기·CSV 가져오기)과 회사 휴무일(추가·영향 미리보기)에 쓴다.
 * 조회 필터(from·to 등)는 범위 밖이어도 결과가 비어 있을 뿐이라 막지 않는다.
 */
public final class AllowedDates {

    public static final int MIN_YEAR = 2000;
    public static final int MAX_YEAR = 2100;
    public static final LocalDate MIN = LocalDate.of(MIN_YEAR, 1, 1);
    public static final LocalDate MAX = LocalDate.of(MAX_YEAR, 12, 31);

    private AllowedDates() {
    }

    public static boolean contains(LocalDate date) {
        return !date.isBefore(MIN) && !date.isAfter(MAX);
    }

    /** 예: 「날짜는 2000-01-01 ~ 2100-12-31 사이여야 합니다 (종료일: 9999-12-31).」 */
    public static String outOfRangeMessage(String label, LocalDate date) {
        return "날짜는 " + MIN + " ~ " + MAX + " 사이여야 합니다 (" + label + ": " + date + ").";
    }

    /** 범위 밖이면 400 VALIDATION_FAILED. null 은 검사하지 않는다 (필수 여부는 따로 검사) */
    public static void require(LocalDate date, String label) {
        if (date != null && !contains(date)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, outOfRangeMessage(label, date));
        }
    }
}
