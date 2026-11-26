package com.rocket.portal.task.entity;

import com.rocket.portal.common.csv.CsvLabeled;

/**
 * 처리 기록 종류 (completion_log.action). 기록은 append only — 취소도 새 줄로 남긴다.
 * csvLabel 은 completion_logs.csv 의 action 값 (완료, 취소, 확인).
 */
public enum CompletionAction implements CsvLabeled {

    COMPLETE("완료"),
    CANCEL("취소"),
    REVIEW("확인"),
    // 더미 팩에는 아래 세 값의 CSV 표기가 없어 정한 이름 (처리 기록은 CSV 로 내보내지 않음)
    REVIEW_CANCEL("확인 취소"),
    MEMO("메모"),
    ATTENTION_RESOLVE("확인 필요 해결");

    private final String csvLabel;

    CompletionAction(String csvLabel) {
        this.csvLabel = csvLabel;
    }

    @Override
    public String csvLabel() {
        return csvLabel;
    }
}
