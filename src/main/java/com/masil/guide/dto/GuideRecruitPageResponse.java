package com.masil.guide.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class GuideRecruitPageResponse {
    private final List<GuideRecruitItem> content;
    private final int page;
    private final int size;
    private final long totalElements;
    private final long totalPages;
}
