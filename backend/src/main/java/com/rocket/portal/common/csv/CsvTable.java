package com.rocket.portal.common.csv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CSV 파일 하나를 읽은 결과.
 *
 * - 열은 순서가 아니라 <b>이름</b>으로 읽는다 (더미 팩 README: 열 순서는 바뀔 수 있음).
 * - 과정 CSV처럼 열 개수가 달라지는 파일(assignee_&lt;영역 code&gt;)도 이름으로 찾는다.
 */
public final class CsvTable {

    private final String source;
    private final List<String> headers;
    private final Map<String, Integer> index;
    private final List<CsvRow> rows;

    CsvTable(String source, List<String> headers, List<List<String>> records) {
        this.source = source;
        this.headers = List.copyOf(headers);
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            if (map.putIfAbsent(headers.get(i), i) != null) {
                throw new CsvFormatException(source + ": 열 이름이 중복되었습니다 (" + headers.get(i) + ")");
            }
        }
        this.index = Collections.unmodifiableMap(map);
        List<CsvRow> list = new ArrayList<>(records.size());
        for (int i = 0; i < records.size(); i++) {
            // 사람이 보는 줄 번호: 1줄은 머리글이므로 데이터는 2줄부터
            list.add(new CsvRow(this, i + 2, records.get(i)));
        }
        this.rows = List.copyOf(list);
    }

    public String source() {
        return source;
    }

    public List<String> headers() {
        return headers;
    }

    public List<CsvRow> rows() {
        return rows;
    }

    public boolean hasColumn(String name) {
        return index.containsKey(name);
    }

    /** 필요한 열이 모두 있는지 확인한다. 없으면 어떤 열이 빠졌는지 알려 준다. */
    public CsvTable requireColumns(String... names) {
        List<String> missing = new ArrayList<>();
        for (String name : names) {
            if (!index.containsKey(name)) {
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            throw new CsvFormatException(source + ": 필요한 열이 없습니다 " + missing);
        }
        return this;
    }

    Integer indexOf(String name) {
        return index.get(name);
    }
}
