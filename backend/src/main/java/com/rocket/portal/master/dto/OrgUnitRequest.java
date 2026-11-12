package com.rocket.portal.master.dto;

/**
 * 조직 단위 등록(POST)·수정(PATCH) 요청 (06-admin-users-master.md). 수정은 바뀐 필드만 보낸다(null = 그대로).
 *
 * @param order    화면 순서. 등록할 때 없으면 맨 뒤
 * @param active   사용 여부. 등록할 때 없으면 true
 * @param isPublic 전체 공개(폐쇄된 조직). 등록할 때 없으면 false (질의응답 10·15·17번)
 */
public record OrgUnitRequest(String name, Integer order, Boolean active, Boolean isPublic) {
}
