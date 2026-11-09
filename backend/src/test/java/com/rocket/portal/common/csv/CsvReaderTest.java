package com.rocket.portal.common.csv;

import com.rocket.portal.user.entity.Role;
import com.rocket.portal.user.entity.UserStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvReaderTest {

    @Test
    @DisplayName("BOM 을 지우고 열 이름으로 값을 읽는다")
    void removesBomAndReadsByName() {
        CsvTable t = CsvReader.parse("t.csv", "﻿name,order,active\n사업 1,1,Y\n");

        assertThat(t.headers()).containsExactly("name", "order", "active");
        CsvRow r = t.rows().getFirst();
        assertThat(r.get("name")).isEqualTo("사업 1");
        assertThat(r.getInt("order")).isEqualTo(1);
        assertThat(r.getYn("active", false)).isTrue();
    }

    @Test
    @DisplayName("열 순서가 바뀌어도 이름으로 같은 값을 읽는다")
    void columnOrderDoesNotMatter() {
        CsvTable a = CsvReader.parse("a.csv", "external_key,assignee_area1,assignee_area2\nC-1,u1@x.com,u2@x.com\n");
        CsvTable b = CsvReader.parse("b.csv", "assignee_area2,external_key,assignee_area1\nu2@x.com,C-1,u1@x.com\n");

        for (CsvTable t : List.of(a, b)) {
            CsvRow r = t.rows().getFirst();
            assertThat(r.get("external_key")).isEqualTo("C-1");
            assertThat(r.get("assignee_area1")).isEqualTo("u1@x.com");
            assertThat(r.get("assignee_area2")).isEqualTo("u2@x.com");
        }
    }

    @Test
    @DisplayName("큰따옴표 안의 쉼표·줄바꿈·\"\" 를 값으로 읽는다")
    void quotedValues() {
        String csv = "key,answer\r\nQA-1,\"오전 10시 전까지, 리더에게 알립니다.\"\r\nQA-2,\"첫 줄\n둘째 줄 \"\"인용\"\"\"\r\n";
        CsvTable t = CsvReader.parse("qa.csv", csv);

        assertThat(t.rows()).hasSize(2);
        assertThat(t.rows().get(0).get("answer")).isEqualTo("오전 10시 전까지, 리더에게 알립니다.");
        assertThat(t.rows().get(1).get("answer")).isEqualTo("첫 줄\n둘째 줄 \"인용\"");
    }

    @Test
    @DisplayName("빈 칸은 null, 여러 값은 ; 로 나눈다, 빈 줄은 건너뛴다")
    void emptyValuesListsAndBlankLines() {
        CsvTable t = CsvReader.parse("u.csv", "email,org_unit,areas\nuser@x.com,, 영역 1 ; 영역 3 \n\n,,\n");

        assertThat(t.rows()).hasSize(1);
        CsvRow r = t.rows().getFirst();
        assertThat(r.get("org_unit")).isNull();
        assertThat(r.getList("areas")).containsExactly("영역 1", "영역 3");
    }

    @Test
    @DisplayName("오류 메시지에 파일 이름과 줄 번호가 들어간다")
    void errorMessageHasLineNumber() {
        CsvTable t = CsvReader.parse("h.csv", "date,name\n2026-10-03,개천절\n2026/10/09,한글날\n");

        assertThat(t.rows().getFirst().getDate("date")).isEqualTo(LocalDate.of(2026, 10, 3));
        assertThatThrownBy(() -> t.rows().get(1).getDate("date"))
                .isInstanceOf(CsvFormatException.class)
                .hasMessageContaining("h.csv 3줄")
                .hasMessageContaining("YYYY-MM-DD");
    }

    @Test
    @DisplayName("필요한 열이 없으면 빠진 열 이름을 알려 준다")
    void missingColumns() {
        CsvTable t = CsvReader.parse("b.csv", "name\n사업 1\n");

        assertThatThrownBy(() -> t.requireColumns("name", "order", "active"))
                .isInstanceOf(CsvFormatException.class)
                .hasMessageContaining("[order, active]");
    }

    @Test
    @DisplayName("닫히지 않은 큰따옴표는 오류")
    void unclosedQuote() {
        assertThatThrownBy(() -> CsvReader.parse("x.csv", "a,b\n1,\"열림\n"))
                .isInstanceOf(CsvFormatException.class)
                .hasMessageContaining("큰따옴표");
    }

    @Test
    @DisplayName("CSV 한국어 값을 코드로 바꾸고, 모르는 값은 허용 값과 함께 오류")
    void csvLabels() {
        CsvRow r = CsvReader.parse("r.csv", "role\n담당자\n").rows().getFirst();

        assertThat(CsvLabeled.fromCsv(Role.class, "리더", r, "role")).isEqualTo(Role.LEADER);
        assertThat(CsvLabeled.fromCsv(UserStatus.class, "승인 대기", r, "status")).isEqualTo(UserStatus.PENDING);
        assertThat(CsvLabeled.find(Role.class, Role.VIEWER_ONLY_CSV_LABEL)).isEmpty();
        assertThatThrownBy(() -> CsvLabeled.fromCsv(Role.class, "감독", r, "role"))
                .hasMessageContaining("r.csv 2줄")
                .hasMessageContaining("담당자, 리더, 관리자");
    }

    @Test
    @DisplayName("저장소의 더미 팩 CSV 를 모두 읽을 수 있다")
    void readsAllDummyPackFiles() {
        Path seed = Path.of("../seed");
        assertThat(CsvReader.read(seed.resolve("02_사용자/users.csv")).rows()).hasSize(21);
        assertThat(CsvReader.read(seed.resolve("04_템플릿/task_templates.csv")).rows()).hasSize(28);
        assertThat(CsvReader.read(seed.resolve("07_물어보기/qa.csv")).rows()).hasSize(14);
        assertThat(CsvReader.read(seed.resolve("07_물어보기/intent_examples.csv")).rows()).hasSize(128);
        assertThat(CsvReader.read(seed.resolve("05_공휴일/holidays.csv")).rows()).hasSize(41);
    }
}
