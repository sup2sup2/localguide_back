package com.masil.localpost.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** comments 한 행입니다. nickname은 목록 조회에서만 채웁니다. */
@Getter
@NoArgsConstructor
public class CommentRow {
    private long commentId;
    private long postId;
    private long userId;
    private String nickname;
    private Long parentCommentId;
    private String content;
    private boolean hidden;
    private LocalDateTime createdAt;

    /** 숨김 댓글은 작성자에게만 보입니다. viewerId는 로그인하지 않았으면 null입니다. */
    public boolean isVisibleTo(Long viewerId) {
        return !hidden || (viewerId != null && viewerId == userId);
    }
}
