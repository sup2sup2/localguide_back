package com.masil.content.dto;

import java.util.List;

public record ContentPageResponse(List<ContentItem> items, int page, int size, long totalElements, long totalPages) {}
