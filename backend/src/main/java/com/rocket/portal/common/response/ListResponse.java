package com.rocket.portal.common.response;

import java.util.List;

/** 페이지 없이 전체를 돌려주는 목록 { "items": [] } (기준 정보 목록 등) */
public record ListResponse<T>(List<T> items) {

    public ListResponse {
        items = List.copyOf(items);
    }
}
