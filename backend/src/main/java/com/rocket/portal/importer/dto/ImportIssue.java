package com.rocket.portal.importer.dto;

/** 줄 오류·경고 하나. 예: {"code": "DATE_FORMAT", "message": "날짜는 YYYY-MM-DD 형식이어야 합니다."} */
public record ImportIssue(String code, String message) {
}
