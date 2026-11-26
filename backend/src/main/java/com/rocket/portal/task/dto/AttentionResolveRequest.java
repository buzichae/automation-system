package com.rocket.portal.task.dto;

/**
 * 확인 필요 해결 요청 (POST /api/tasks/{id}/attention/resolve, 명세서에 없음, 운영 측 요청). 본문 없이 보내도 된다.
 *
 * @param memo 해결 사유 (선택). 처리 기록에 남는다
 */
public record AttentionResolveRequest(String memo) {
}
