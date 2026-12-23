package com.masil.admin.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 숨김·공개 처리 결과입니다. contentType은 경로 값(post, recruit, comment), hidden은 처리한 뒤의 값입니다. */
@Getter
@AllArgsConstructor
public class AdminHideResponse {
    private final String contentType;
    private final String id;
    private final boolean hidden;
}
