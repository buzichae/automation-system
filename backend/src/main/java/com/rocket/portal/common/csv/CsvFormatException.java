package com.rocket.portal.common.csv;

/** CSV 형식이나 값이 잘못되었을 때. 메시지에 파일 이름과 줄 번호를 담는다. */
public class CsvFormatException extends RuntimeException {

    public CsvFormatException(String message) {
        super(message);
    }
}
