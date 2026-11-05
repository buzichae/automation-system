package com.rocket.portal.common.csv;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;

/**
 * CSV 한 줄. 값은 앞뒤 공백을 지운 문자열로 다루고, 빈 칸은 null 로 본다.
 */
public final class CsvRow {

    private final CsvTable table;
    private final int lineNo;
    private final List<String> values;

    CsvRow(CsvTable table, int lineNo, List<String> values) {
        this.table = table;
        this.lineNo = lineNo;
        this.values = values;
    }

    /** 오류 메시지에 쓰는 줄 번호 (머리글이 1줄) */
    public int lineNo() {
        return lineNo;
    }

    /** 값이 비어 있으면 null */
    public String get(String column) {
        Integer i = table.indexOf(column);
        if (i == null) {
            throw new CsvFormatException(table.source() + ": 열이 없습니다 (" + column + ")");
        }
        if (i >= values.size()) {
            return null;
        }
        String value = values.get(i).strip();
        return value.isEmpty() ? null : value;
    }

    /** 반드시 값이 있어야 하는 칸 */
    public String required(String column) {
        String value = get(column);
        if (value == null) {
            throw error(column + " 값이 비어 있습니다");
        }
        return value;
    }

    public Integer getInt(String column) {
        String value = get(column);
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw error(column + " 값이 숫자가 아닙니다 (" + value + ")");
        }
    }

    /** 날짜 형식은 YYYY-MM-DD */
    public LocalDate getDate(String column) {
        String value = get(column);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw error(column + " 날짜 형식이 YYYY-MM-DD 가 아닙니다 (" + value + ")");
        }
    }

    /** Y / N 값. 비어 있으면 defaultValue */
    public boolean getYn(String column, boolean defaultValue) {
        String value = get(column);
        if (value == null) {
            return defaultValue;
        }
        return switch (value) {
            case "Y", "y" -> true;
            case "N", "n" -> false;
            default -> throw error(column + " 값은 Y 또는 N 이어야 합니다 (" + value + ")");
        };
    }

    /** 여러 값은 ; 로 구분 (예: "영역 1;영역 3"). 비어 있으면 빈 목록 */
    public List<String> getList(String column) {
        String value = get(column);
        if (value == null) {
            return List.of();
        }
        return Arrays.stream(value.split(";"))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /** 이 줄의 위치를 담은 예외를 만든다 */
    public CsvFormatException error(String message) {
        return new CsvFormatException(table.source() + " " + lineNo + "줄: " + message);
    }
}
