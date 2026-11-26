package com.rocket.portal.master.dto;

/**
 * 영역 등록(POST)·수정(PATCH) 요청 (06-admin-users-master.md). 수정은 바뀐 필드만 보낸다(null = 그대로).
 *
 * @param code              등록할 때만. 가져오기 CSV 열 이름이 assignee_&lt;code&gt; 가 된다. 수정에서 다른 값을 주면 400
 * @param order             화면 순서. 등록할 때 없으면 맨 뒤
 * @param canViewOtherAreas 다른 영역 열람 허용. 등록할 때 없으면 false
 * @param delegationEnabled 대리 사용 여부. 등록할 때 없으면 false
 * @param active            사용 여부. 등록할 때 없으면 true
 */
public record AreaRequest(String code, String name, Integer order, Boolean canViewOtherAreas,
                          Boolean delegationEnabled, Boolean active) {
}
