package com.rocket.portal.master.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/** 공휴일 출처 (holiday.source) */
public enum HolidaySource implements CsvLabeled {

    /** 공공데이터포털 특일 정보 API */
    API("API"),
    /** 관리자가 직접 넣은 회사 휴무일 등 */
    MANUAL("수동");

    private final String csvLabel;

    HolidaySource(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
