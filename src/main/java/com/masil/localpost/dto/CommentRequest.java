package com.masil.localpost.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 댓글 작성 값입니다. parentCommentId를 보내면 그 댓글의 대댓글이 됩니다. */
@Getter
@NoArgsConstructor
public class CommentRequest {
    private String content;
    private Long parentCommentId;
}
