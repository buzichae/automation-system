package com.rocket.portal.master.dto;

import com.rocket.portal.master.entity.OrgUnit;

/**
 * 조직 단위 (01-auth.md GET /api/org-units).
 *
 * @param isPublic 전체 공개(폐쇄된 조직). 모든 리더에게 보이고 담당자에게는 안 보임
 */
public record OrgUnitResponse(Long id, String name, int order, boolean active, boolean isPublic) {

    public static OrgUnitResponse from(OrgUnit o) {
        return new OrgUnitResponse(o.getId(), o.getName(), o.getSortOrder(), o.isActive(), o.isPublicOrg());
    }
}
