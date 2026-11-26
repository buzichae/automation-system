package com.rocket.portal.common.csv;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * CSV 의 한국어 값과 코드 값을 이어 주는 enum 용 인터페이스.
 * 예: users.csv status 「활성」 ↔ {@code ACTIVE}
 *
 * DB·API 에는 enum 이름(영문 대문자)을 쓰고, CSV 가져오기·내보내기에만 csvLabel 을 쓴다.
 */
public interface CsvLabeled {

    String csvLabel();

    /** 라벨로 찾기. 없으면 빈 값 */
    static <E extends Enum<E> & CsvLabeled> Optional<E> find(Class<E> type, String label) {
        if (label == null) {
            return Optional.empty();
        }
        String target = label.strip();
        return Arrays.stream(type.getEnumConstants())
                .filter(e -> e.csvLabel().equals(target))
                .findFirst();
    }

    /** 라벨로 찾기. 없으면 해당 줄 오류 (허용 값 목록을 함께 알려 줌) */
    static <E extends Enum<E> & CsvLabeled> E fromCsv(Class<E> type, String label, CsvRow row, String column) {
        return find(type, label).orElseThrow(() -> row.error(
                column + " 값을 알 수 없습니다 (" + label + "). 허용 값: " + labels(type)));
    }

    static <E extends Enum<E> & CsvLabeled> String labels(Class<E> type) {
        return Arrays.stream(type.getEnumConstants())
                .map(CsvLabeled::csvLabel)
                .collect(Collectors.joining(", "));
    }
}
