package com.masil.localpost.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Builder;
import lombok.Getter;

/** 댓글 한 건입니다. deletable은 작성자일 때 true입니다. 대댓글의 replies는 항상 빈 배열입니다. */
@Getter
@Builder
public class CommentResponse {
    private final String commentId;
    private final String parentCommentId;
    private final String nickname;
    private final String content;
    private final boolean deletable;
    private final boolean hidden;
    private final LocalDateTime createdAt;
    private final List<CommentResponse> replies;

    public static CommentResponse of(CommentRow row, Long viewerId, List<CommentResponse> replies) {
        return CommentResponse.builder()
                .commentId(Long.toString(row.getCommentId()))
                .parentCommentId(row.getParentCommentId() == null ? null : Long.toString(row.getParentCommentId()))
                .nickname(row.getNickname())
                .content(row.getContent())
                .deletable(viewerId != null && viewerId == row.getUserId())
                .hidden(row.isHidden())
                .createdAt(row.getCreatedAt())
                .replies(replies)
                .build();
    }
}
