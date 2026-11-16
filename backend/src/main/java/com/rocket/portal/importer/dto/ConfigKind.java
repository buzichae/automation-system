package com.rocket.portal.importer.dto;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;

import java.util.Arrays;
import java.util.List;

/**
 * 설정 내보내기·가져오기 종류 (08-admin-system.md, 기능 F26). v4: intents·qa 는 NLP 가 원본이라 Spring 에서 빠짐.
 */
public enum ConfigKind {
    TEMPLATES("templates", "TEMPLATE", List.of("templates")),
    LISTS("lists", "LIST", List.of("businesses", "orgUnits", "areas")),
    SETTINGS("settings", "SETTING", List.of("settings"));

    /** API 의 kind 값이자 파일의 kind */
    private final String param;
    /** import_job.job_type */
    private final String jobType;
    /** 파일 안 묶음 이름 (미리보기 changes 의 target), 적용 순서 */
    private final List<String> targets;

    ConfigKind(String param, String jobType, List<String> targets) {
        this.param = param;
        this.jobType = jobType;
        this.targets = targets;
    }

    public String param() {
        return param;
    }

    public String jobType() {
        return jobType;
    }

    public List<String> targets() {
        return targets;
    }

    /** API kind 값 → 종류. 없거나 모르면 400 */
    public static ConfigKind of(String param) {
        return Arrays.stream(values()).filter(k -> k.param.equals(param)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "kind 는 templates, lists, settings 중 하나여야 합니다."));
    }

    /** import_job.job_type → 종류 (과정 가져오기 COURSE 는 해당 없음) */
    public static ConfigKind ofJobType(String jobType) {
        return Arrays.stream(values()).filter(k -> k.jobType.equals(jobType)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("설정 가져오기 작업이 아닙니다: " + jobType));
    }
}
