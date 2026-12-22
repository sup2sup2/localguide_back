package com.masil.admin.domain;

import java.util.Arrays;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 관리자가 숨기거나 지울 수 있는 콘텐츠 종류입니다. 경로의 {contentType} 값(post, recruit, comment)과 대응합니다. */
@Getter
@RequiredArgsConstructor
public enum AdminContentType {
    POST("post"),
    RECRUIT("recruit"),
    COMMENT("comment");

    private final String pathValue;

    /** 경로 값과 정확히 같아야 합니다(소문자). 다른 값이면 400 INVALID_REQUEST입니다. */
    public static AdminContentType from(String pathValue) {
        return Arrays.stream(values()).filter(type -> type.pathValue.equals(pathValue)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REQUEST));
    }
}
