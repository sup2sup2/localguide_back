package com.masil.localpost.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 등록한 추천 글의 ID입니다. */
@Getter
@AllArgsConstructor
public class LocalPostIdResponse {
    private final String postId;
}
