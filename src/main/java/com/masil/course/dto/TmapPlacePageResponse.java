package com.masil.course.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class TmapPlacePageResponse {
    private final List<TmapPlaceResponse> content;
    private final int page;
    private final int size;
    private final long totalElements;
    private final long totalPages;
}
