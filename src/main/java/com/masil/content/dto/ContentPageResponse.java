package com.masil.content.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class ContentPageResponse {
    private List<ContentItem> content;
    private int page;
    private int size;
    private long totalElements;
    private long totalPages;
}
