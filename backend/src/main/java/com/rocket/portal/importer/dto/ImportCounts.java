package com.rocket.portal.importer.dto;

/** 분류별 건수 */
public record ImportCounts(int add, int change, int same, int missing, int error) {
}
