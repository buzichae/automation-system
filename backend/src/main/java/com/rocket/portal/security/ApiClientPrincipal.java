package com.rocket.portal.security;

import java.util.Set;

/**
 * 서비스 토큰으로 인증한 다른 시스템 (연동 API 전용, {@link ServiceTokenFilter}).
 * 사람({@link CurrentUser})과 섞이지 않게 따로 둔다: 연동 API 는 이것만, 일반 API 는 세션 사람만 받는다.
 *
 * @param businessIds 허용 사업 ID. 비어 있으면 모든 사업
 */
public record ApiClientPrincipal(long id, String name, String scope, Set<Long> businessIds) {

    public boolean allowsAllBusinesses() {
        return businessIds.isEmpty();
    }

    public boolean allows(long businessId) {
        return businessIds.isEmpty() || businessIds.contains(businessId);
    }
}
