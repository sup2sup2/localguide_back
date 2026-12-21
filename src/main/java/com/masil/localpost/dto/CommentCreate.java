package com.masil.localpost.dto;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 새 댓글입니다. 넣은 뒤 MyBatis가 commentId를 채웁니다. */
@Getter
@Builder
public class CommentCreate {
    private Long commentId;
    private final long postId;
    private final long userId;
    private final Long parentCommentId;
    private final String content;
}
