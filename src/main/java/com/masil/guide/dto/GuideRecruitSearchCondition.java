package com.masil.guide.dto;

import java.util.Set;
import java.util.regex.Pattern;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 모집 글 목록 조회 조건입니다. regionCode는 시/도(2자리)나 시/군/구(5자리)이고, 있는 지역인지는 서비스에서 확인합니다. */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GuideRecruitSearchCondition {
    public static final int DEFAULT_SIZE = 12;
    public static final int MAX_SIZE = 50;
    public static final int MAX_PAGE = 1000;
    private static final Set<String> STATUSES = Set.of("OPEN", "CLOSED", "CANCELED");
    private static final Pattern REGION_CODE = Pattern.compile("\\d{2}|\\d{5}");

    private final String regionCode;
    private final String status;
    private final int page;
    private final int size;

    public static GuideRecruitSearchCondition of(String regionCode, String status, int page, int size) {
        regionCode = clean(regionCode);
        status = clean(status);
        if (page < 1 || page > MAX_PAGE || size < 1 || size > MAX_SIZE
                || (status != null && !STATUSES.contains(status))
                || (regionCode != null && !REGION_CODE.matcher(regionCode).matches())) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        return new GuideRecruitSearchCondition(regionCode, status, page, size);
    }

    /** 시/군/구 코드의 앞 2자리가 시/도입니다. */
    public String getSidoCode() {
        return regionCode == null ? null : regionCode.substring(0, 2);
    }

    /** 시/도만 골랐으면 null입니다. */
    public String getSigunguCode() {
        return regionCode == null || regionCode.length() == 2 ? null : regionCode;
    }

    public long getOffset() {
        return (page - 1L) * size;
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
