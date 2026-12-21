package com.masil.admin.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 관리자 목록의 페이지 응답입니다(docs/conventions.md "페이징"). */
@Getter
@AllArgsConstructor
public class AdminPageResponse<T> {
    private final List<T> content;
    private final int page;
    private final int size;
    private final long totalElements;
    private final long totalPages;

    public static <T> AdminPageResponse<T> of(List<T> content, AdminPageRequest request, long totalElements) {
        return new AdminPageResponse<>(content, request.getPage(), request.getSize(), totalElements,
                Math.ceilDiv(totalElements, request.getSize()));
    }
}
