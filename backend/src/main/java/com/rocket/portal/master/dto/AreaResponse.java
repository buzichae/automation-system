package com.rocket.portal.master.dto;

import com.rocket.portal.master.entity.Area;

/**
 * 영역 (01-auth.md GET /api/areas).
 *
 * @param canViewOtherAreas 이 영역 담당자가 맡은 과정의 다른 영역 할 일을 볼 수 있는지 (보기만)
 * @param delegationEnabled 다른 담당자에게 맡길 수 있는 영역인지
 */
public record AreaResponse(Long id, String code, String name, int order,
                           boolean canViewOtherAreas, boolean delegationEnabled, boolean active) {

    public static AreaResponse from(Area a) {
        return new AreaResponse(a.getId(), a.getCode(), a.getName(), a.getSortOrder(),
                a.isAllowCrossAreaView(), a.isDelegationEnabled(), a.isActive());
    }
}
