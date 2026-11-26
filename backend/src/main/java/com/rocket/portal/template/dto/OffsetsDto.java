package com.rocket.portal.template.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 오프셋 { default, long, short } (달력 일수, 음수 = 기준일 전). 길이별 값이 null 이면 default 를 쓴다.
 * JSON 이름이 Java 예약어라 @JsonProperty 로 맞춘다.
 */
public record OffsetsDto(
        @JsonProperty("default") Integer defaultOffset,
        @JsonProperty("long") Integer longOffset,
        @JsonProperty("short") Integer shortOffset
) {
}
