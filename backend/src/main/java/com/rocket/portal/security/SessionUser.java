package com.rocket.portal.security;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

/**
 * 세션(DB, spring_session)에 저장하는 로그인 정보. 상태·역할은 저장하지 않고 요청마다 DB 에서 읽는다.
 *
 * @param userId  app_user.id
 * @param loginAt 로그인 시각. 최대 유지 시간(12시간, 질의응답 41번) 판정에 쓴다
 */
public record SessionUser(Long userId, Instant loginAt) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
