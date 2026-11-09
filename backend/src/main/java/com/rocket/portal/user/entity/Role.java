package com.rocket.portal.user.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/**
 * 역할 (user_role.role).
 *
 * 열람 전용 역할은 만들지 않는다 (운영 측 추가 답변).
 * CSV 의 「열람 전용」은 역할 없음으로 처리하므로 이 enum 에 없다 → {@link #VIEWER_ONLY_CSV_LABEL}
 */
public enum Role implements CsvLabeled {

    ASSIGNEE("담당자"),
    LEADER("리더"),
    ADMIN("관리자");

    /** CSV 에 나올 수 있지만 역할로 만들지 않는 값 */
    public static final String VIEWER_ONLY_CSV_LABEL = "열람 전용";

    private final String csvLabel;

    Role(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
