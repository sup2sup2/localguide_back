package com.masil.content.dto;

import java.util.Set;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

public record ContentSearchCondition(int page, int size, String source, String sort, String region, String district,
                                    Integer type, String keyword) {
    public static final int MAX_PAGE = 1000;
    public static final int MAX_SIZE = 50;
    private static final Set<String> SOURCES = Set.of("all", "tour", "local");
    private static final Set<String> SORTS = Set.of("latest", "name", "likes");
    private static final Set<Integer> TYPES = Set.of(12, 14, 15, 25, 28, 32, 38, 39);

    public ContentSearchCondition {
        region = clean(region);
        district = clean(district);
        keyword = clean(keyword);
        if (page < 1 || page > MAX_PAGE || size < 1 || size > MAX_SIZE || !SOURCES.contains(source) || !SORTS.contains(sort)
                || (type != null && !TYPES.contains(type)) || (district != null && region == null)) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        if (tooLong(region) || tooLong(district) || tooLong(keyword)) {
            throw new BusinessException(ErrorCode.KEYWORD_TOO_LONG);
        }
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private static boolean tooLong(String text) {
        return text != null && text.codePointCount(0, text.length()) > 100;
    }
}
