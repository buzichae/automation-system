package com.rocket.portal.common.sql;

/** LIKE 검색어 만들기. 검색어의 %, _ 는 글자 그대로 찾도록 이스케이프한다 (SQL 에 ESCAPE '!' 를 붙여 쓴다) */
public final class SqlLike {

    public static final char ESCAPE = '!';

    private SqlLike() {
    }

    /** 부분 일치 패턴: 소문자로 바꾸고 앞뒤에 % (lower(column) LIKE :q ESCAPE '!') */
    public static String contains(String q) {
        StringBuilder b = new StringBuilder("%");
        for (char ch : q.strip().toLowerCase().toCharArray()) {
            if (ch == ESCAPE || ch == '%' || ch == '_') {
                b.append(ESCAPE);
            }
            b.append(ch);
        }
        return b.append('%').toString();
    }
}
