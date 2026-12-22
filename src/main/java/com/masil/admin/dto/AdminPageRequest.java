package com.masil.admin.dto;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** 관리자 목록의 페이지 조건입니다. page는 1부터이고, 범위를 벗어나면 400 INVALID_PAGE_REQUEST입니다. */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AdminPageRequest {
    public static final int DEFAULT_SIZE = 12;
    public static final int MAX_SIZE = 50;
    public static final int MAX_PAGE = 1000;

    private final int page;
    private final int size;

    public static AdminPageRequest of(int page, int size) {
        if (page < 1 || page > MAX_PAGE || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        return new AdminPageRequest(page, size);
    }

    public long getOffset() {
        return (page - 1L) * size;
    }
}
