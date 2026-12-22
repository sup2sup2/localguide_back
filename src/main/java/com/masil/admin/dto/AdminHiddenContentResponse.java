package com.masil.admin.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 숨긴 콘텐츠 한 건입니다. contentType은 경로 값(post, recruit, comment)입니다.
 * title은 추천 글·모집 글에만, postId(소속 글)와 content(댓글 내용)는 댓글에만 있고 나머지는 null입니다.
 */
@Getter
@NoArgsConstructor
public class AdminHiddenContentResponse {
    private String contentType;
    private String id;
    private String postId;
    private String title;
    private String content;
    private String authorId;
    private String authorNickname;
    private LocalDateTime createdAt;
}
