package com.rocket.portal.user.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/** 계정 상태 (app_user.status) */
public enum UserStatus implements CsvLabeled {

    /** 처음 로그인한 계정. /api/me, 로그아웃 외 모든 API 에서 403 ACCOUNT_PENDING */
    PENDING("승인 대기"),
    ACTIVE("활성"),
    /** 로그인 거부 (403 ACCOUNT_INACTIVE) */
    INACTIVE("비활성");

    private final String csvLabel;

    UserStatus(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
