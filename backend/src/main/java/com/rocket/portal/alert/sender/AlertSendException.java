package com.rocket.portal.alert.sender;

import java.io.Serial;

/** 알림 발송 실패. 메시지에 웹훅 주소(비밀값)를 넣지 않는다 */
public class AlertSendException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    public AlertSendException(String message) {
        super(message);
    }

    public AlertSendException(String message, Throwable cause) {
        super(message, cause);
    }
}
