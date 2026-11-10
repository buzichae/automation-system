package com.rocket.portal.master.dto;

import com.rocket.portal.master.entity.Business;

/** 사업 (01-auth.md GET /api/businesses). 템플릿·과정 화면의 사업 고르기에 쓴다 */
public record BusinessResponse(Long id, String name, int order, boolean active) {

    public static BusinessResponse from(Business b) {
        return new BusinessResponse(b.getId(), b.getName(), b.getSortOrder(), b.isActive());
    }
}
