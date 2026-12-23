package com.masil.localpost.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.text.VisibleText;
import com.masil.localpost.dao.CommentDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.CommentCreate;
import com.masil.localpost.dto.CommentIdResponse;
import com.masil.localpost.dto.CommentRequest;
import com.masil.localpost.dto.CommentResponse;
import com.masil.localpost.dto.CommentRow;

import lombok.RequiredArgsConstructor;

/**
 * 추천 글의 댓글과 1단계 대댓글(F501)입니다. 볼 수 없는 숨김 글의 댓글은 글이 없는 것처럼 404입니다.
 * 숨김 댓글은 작성자에게만 보이고, 댓글이 보이지 않으면 그 대댓글도 보이지 않습니다.
 */
@Service
@RequiredArgsConstructor
public class CommentService {
    static final int MAX_CONTENT_LENGTH = 1_000;

    private final CommentDao comments;
    private final LocalPostDao posts;

    /** 댓글을 작성 순서로, 대댓글은 각 댓글의 replies에 담아 돌려줍니다. viewerId는 로그인하지 않았으면 null입니다. */
    @Transactional(readOnly = true)
    public List<CommentResponse> getComments(Long viewerId, long postId) {
        posts.findPost(postId).filter(post -> post.isVisibleTo(viewerId)).orElseThrow(CommentService::notFound);
        List<CommentResponse> result = new ArrayList<>();
        Map<Long, List<CommentResponse>> repliesByParent = new HashMap<>();
        // 대댓글은 부모보다 나중에 쓰므로 작성 순서로 읽으면 부모가 항상 먼저 나옵니다.
        for (CommentRow row : comments.findComments(postId)) {
            if (!row.isVisibleTo(viewerId)) {
                continue;
            }
            if (row.getParentCommentId() == null) {
                List<CommentResponse> replies = new ArrayList<>();
                repliesByParent.put(row.getCommentId(), replies);
                result.add(CommentResponse.of(row, viewerId, replies));
            } else if (repliesByParent.containsKey(row.getParentCommentId())) {
                repliesByParent.get(row.getParentCommentId()).add(CommentResponse.of(row, viewerId, List.of()));
            }
        }
        return result;
    }

    /** parentCommentId가 있으면 대댓글입니다. 대댓글에는 답글을 달 수 없습니다. */
    @Transactional
    public CommentIdResponse create(long userId, long postId, CommentRequest request) {
        String content = request == null || request.getContent() == null ? "" : request.getContent().strip();
        if (VisibleText.isBlank(content) || content.codePointCount(0, content.length()) > MAX_CONTENT_LENGTH) {
            throw invalid();
        }
        // 글을 잠가, 확인한 글이나 부모 댓글이 저장하기 전에 지워지지 않게 합니다.
        posts.findPostForUpdate(postId).filter(post -> post.isVisibleTo(userId))
                .orElseThrow(CommentService::notFound);
        if (request.getParentCommentId() != null) {
            CommentRow parent = comments.findComment(request.getParentCommentId())
                    .filter(row -> row.getPostId() == postId && row.isVisibleTo(userId))
                    .orElseThrow(CommentService::notFound);
            if (parent.getParentCommentId() != null) {
                throw invalid();
            }
        }
        CommentCreate comment = CommentCreate.builder().postId(postId).userId(userId)
                .parentCommentId(request.getParentCommentId()).content(content).build();
        comments.insertComment(comment);
        return new CommentIdResponse(Long.toString(comment.getCommentId()));
    }

    /** 댓글을 지우면 대댓글도 함께 지워집니다. 남의 댓글은 403, 볼 수 없는 숨김 댓글은 404입니다. */
    @Transactional
    public void delete(long userId, long commentId) {
        CommentRow comment = comments.findComment(commentId).orElseThrow(CommentService::notFound);
        if (comment.getUserId() != userId) {
            throw comment.isHidden() ? notFound() : new BusinessException(ErrorCode.FORBIDDEN);
        }
        // 이 댓글에 대댓글을 쓰는 요청과 겹치지 않도록 작성할 때처럼 글을 먼저 잠급니다.
        posts.findPostForUpdate(comment.getPostId());
        comments.deleteComment(commentId);
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
