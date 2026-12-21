package com.masil.localpost.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 작성한 댓글의 ID입니다. */
@Getter
@AllArgsConstructor
public class CommentIdResponse {
    private final String commentId;
}
