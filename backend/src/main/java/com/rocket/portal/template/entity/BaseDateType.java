package com.rocket.portal.template.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/** 마감 기준일 종류 (task_template.base_date_type, CSV 열 base) */
public enum BaseDateType implements CsvLabeled {

    START_DATE("시작일"),
    END_DATE("종료일"),
    /** 월 주기마다 할 일을 하나씩 만든다 (cycle_no 1부터) */
    MONTHLY_CYCLE_END("월주기종료일"),
    /** 상시 업무: 마감 없음, 과정별 1개, 메모만 가능 */
    ALWAYS("상시");

    private final String csvLabel;

    BaseDateType(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
