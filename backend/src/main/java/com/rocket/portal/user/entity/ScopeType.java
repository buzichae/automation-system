package com.rocket.portal.user.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/**
 * 역할 범위 유형 (user_role.scope_type).
 * ORG_UNIT·AREA 는 scope_value 에 조직 단위 ID·영역 ID 를 넣고, ALL 은 scope_value 가 NULL.
 */
public enum ScopeType implements CsvLabeled {

    ORG_UNIT("조직 단위"),
    AREA("영역"),
    ALL("전체");

    private final String csvLabel;

    ScopeType(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
