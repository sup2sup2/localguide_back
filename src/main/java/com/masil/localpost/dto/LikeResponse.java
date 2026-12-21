package com.masil.localpost.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 좋아요를 누르거나 취소한 뒤의 상태와 글의 좋아요 수입니다. */
@Getter
@AllArgsConstructor
public class LikeResponse {
    private final boolean liked;
    private final int likeCount;
}
