package com.rocket.portal.course.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/**
 * 과정 길이 구분 (course.length_type).
 *
 * 서버가 시작일·종료일로 계산한다 → {@link com.rocket.portal.schedule.LengthTypeCalculator}
 * CSV 의 length_type 열(장기/단기)은 있어도 무시한다 (운영 측 추가 답변).
 * csvLabel 은 내보내기·화면 표기용.
 */
public enum LengthType implements CsvLabeled {

    LONG("장기"),
    SHORT("단기");

    private final String csvLabel;

    LengthType(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
