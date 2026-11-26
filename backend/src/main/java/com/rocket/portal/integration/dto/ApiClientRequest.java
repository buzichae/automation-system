package com.rocket.portal.integration.dto;

import java.util.List;

/**
 * 서비스 토큰 발급 (08-admin-system.md POST /api/admin/api-clients).
 *
 * @param scope      READ · WRITE (지금 연동 API 는 조회만 있어 WRITE 도 조회만 함)
 * @param businesses 허용 사업 이름. 없거나 빈 배열이면 모든 사업
 */
public record ApiClientRequest(String name, String scope, List<String> businesses) {
}
