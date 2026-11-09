package com.rocket.portal.common.csv;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * CSV 읽기 (RFC 4180).
 *
 * - UTF-8, 맨 앞 BOM 제거 (더미 팩 CSV는 엑셀용으로 BOM 포함)
 * - 큰따옴표로 감싼 값 안의 쉼표·줄바꿈·"" 처리 (Q&A 답변처럼 쉼표가 들어간 값)
 * - 줄바꿈은 LF / CRLF 모두 허용
 * - 완전히 빈 줄은 건너뜀
 *
 * 과정 CSV 가져오기(F24)에서도 같은 읽기 규칙을 쓴다.
 */
public final class CsvReader {

    private static final char BOM = '﻿';

    private CsvReader() {
    }

    public static CsvTable read(Path file) {
        try {
            return parse(file.getFileName().toString(), Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("CSV 파일을 읽을 수 없습니다: " + file, e);
        }
    }

    /**
     * @param source 오류 메시지에 쓸 이름 (보통 파일 이름)
     */
    public static CsvTable parse(String source, String content) {
        if (!content.isEmpty() && content.charAt(0) == BOM) {
            content = content.substring(1);
        }
        List<List<String>> records = parseRecords(source, content);
        if (records.isEmpty()) {
            throw new CsvFormatException(source + ": 머리글(열 이름) 줄이 없습니다");
        }
        List<String> headers = records.getFirst().stream().map(String::strip).toList();
        return new CsvTable(source, headers, records.subList(1, records.size()));
    }

    private static List<List<String>> parseRecords(String source, String content) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean fieldStarted = false;
        int length = content.length();

        for (int i = 0; i < length; i++) {
            char c = content.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < length && content.charAt(i + 1) == '"') {
                        field.append('"');   // "" → "
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }
            switch (c) {
                case '"' -> {
                    inQuotes = true;
                    fieldStarted = true;
                }
                case ',' -> {
                    record.add(field.toString());
                    field.setLength(0);
                    fieldStarted = true;
                }
                case '\r' -> {
                    // CRLF 의 CR 은 무시, 뒤따르는 LF 에서 줄을 끝냄
                }
                case '\n' -> {
                    endRecord(records, record, field, fieldStarted);
                    record = new ArrayList<>();
                    fieldStarted = false;
                }
                default -> {
                    field.append(c);
                    fieldStarted = true;
                }
            }
        }
        if (inQuotes) {
            throw new CsvFormatException(source + ": 닫히지 않은 큰따옴표가 있습니다");
        }
        endRecord(records, record, field, fieldStarted);
        return records;
    }

    private static void endRecord(List<List<String>> records, List<String> record,
                                  StringBuilder field, boolean fieldStarted) {
        // 아무 내용 없는 빈 줄(마지막 줄바꿈 포함)은 건너뜀
        if (record.isEmpty() && !fieldStarted && field.isEmpty()) {
            return;
        }
        record.add(field.toString());
        field.setLength(0);
        // 공백이나 쉼표만 있는 줄(엑셀에서 지운 줄 등)도 건너뜀
        if (record.stream().allMatch(String::isBlank)) {
            return;
        }
        records.add(record);
    }
}
