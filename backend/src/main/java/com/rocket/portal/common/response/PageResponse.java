package com.rocket.portal.common.response;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * 페이지 목록 { "items": [], "page": 1, "size": 20, "total": 134 } (명세서 v4 README 공통 규칙). page 는 1부터.
 */
public record PageResponse<T>(List<T> items, int page, int size, long total) {

    public PageResponse {
        items = List.copyOf(items);
    }

    /** Spring Data 의 Page(0부터) → 명세서 형식(1부터) */
    public static <E, T> PageResponse<T> of(Page<E> page, Function<List<E>, List<T>> mapper) {
        return new PageResponse<>(mapper.apply(page.getContent()), page.getNumber() + 1, page.getSize(),
                page.getTotalElements());
    }
}
