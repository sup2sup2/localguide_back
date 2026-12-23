package com.masil.content.dto;

import java.text.Normalizer;
import java.util.Set;
import java.util.regex.Pattern;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 통합 목록 조회 조건입니다. 형식 검증은 여기서, 지역 코드 존재 여부는 서비스에서 확인합니다. */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ContentSearchCondition {
    public static final int PAGE_SIZE = 12;
    public static final int MAX_PAGE = 1000;
    private static final int MAX_KEYWORD_LENGTH = 100;
    private static final Set<String> SOURCES = Set.of("ALL", "TOUR", "LOCAL");
    private static final Set<String> SORTS = Set.of("latest", "title", "likes");
    private static final Set<Integer> CONTENT_TYPES = Set.of(12, 14, 15, 25, 28, 32, 38, 39);
    private static final Pattern SIDO_CODE = Pattern.compile("\\d{2}");
    private static final Pattern SIGUNGU_CODE = Pattern.compile("\\d{5}");

    private final String source;
    private final String sidoCode;
    private final String sigunguCode;
    private final Integer contentTypeId;
    private final String keyword;
    private final String sort;
    private final int page;

    public static ContentSearchCondition of(String source, String sidoCode, String sigunguCode,
                                            Integer contentTypeId, String keyword, String sort,
                                            int page, Integer size) {
        sidoCode = clean(sidoCode);
        sigunguCode = clean(sigunguCode);
        keyword = clean(keyword);
        if (keyword != null) {
            // 맥에서 복사한 글자(NFD)는 DB에 완성된 글자로 들어 있는 이름과 맞지 않습니다.
            keyword = Normalizer.normalize(keyword, Normalizer.Form.NFC);
        }
        if (!SOURCES.contains(source) || !SORTS.contains(sort) || page < 1 || page > MAX_PAGE
                || (size != null && size != PAGE_SIZE)
                || (contentTypeId != null && !CONTENT_TYPES.contains(contentTypeId))
                || (sidoCode != null && !SIDO_CODE.matcher(sidoCode).matches())
                || (sigunguCode != null && (sidoCode == null || !SIGUNGU_CODE.matcher(sigunguCode).matches()))) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        if (keyword != null && keyword.codePointCount(0, keyword.length()) > MAX_KEYWORD_LENGTH) {
            throw new BusinessException(ErrorCode.KEYWORD_TOO_LONG);
        }
        return new ContentSearchCondition(source, sidoCode, sigunguCode, contentTypeId, keyword, sort, page);
    }

    public int getSize() {
        return PAGE_SIZE;
    }

    public long getOffset() {
        return (page - 1L) * PAGE_SIZE;
    }

    /** MySQL LIKE 패턴입니다. '!'를 이스케이프 문자로 씁니다. */
    public String getKeywordPattern() {
        if (keyword == null) {
            return null;
        }
        return "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
