package com.masil.localpost.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.localpost.dao.LikeDao;
import com.masil.localpost.dao.LocalPostDao;
import com.masil.localpost.dto.LikeResponse;
import com.masil.localpost.dto.LocalPostRow;

import lombok.RequiredArgsConstructor;

/**
 * 추천 글 좋아요(F501)입니다. likes와 local_posts.like_count를 같은 트랜잭션에서 바꿉니다.
 * 항상 글 행을 먼저 잠그므로, 같은 글의 좋아요는 차례로 처리되어 수가 어긋나지 않습니다.
 */
@Service
@RequiredArgsConstructor
public class LikeService {
    private final LikeDao likes;
    private final LocalPostDao posts;
    private final LikedPostReader likedPosts;

    /** 누르지 않았으면 누르고, 눌렀으면 취소합니다. */
    @Transactional
    public LikeResponse toggle(long userId, long postId) {
        LocalPostRow post = posts.findPostForUpdate(postId).filter(row -> row.isVisibleTo(userId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        boolean liked = !likes.existsLike(postId, userId);
        int change = liked ? 1 : -1;
        if (liked) {
            likes.insertLike(postId, userId);
        } else {
            likes.deleteLike(postId, userId);
        }
        likes.changeLikeCount(postId, change);
        return new LikeResponse(liked, post.getLikeCount() + change);
    }

    /** 회원 탈퇴용입니다. 회원이 누른 좋아요를 모두 취소합니다. 회원 행을 먼저 잠근 트랜잭션에서 부릅니다. */
    @Transactional
    public void cancelAll(long userId) {
        for (long postId : likedPosts.findPostIds(userId)) {
            // 목록을 읽은 뒤 글이 지워졌거나 좋아요가 취소됐을 수 있어, 글을 잠그고 실제로 지운 만큼만 줄입니다.
            if (posts.findPostForUpdate(postId).isPresent() && likes.deleteLike(postId, userId) > 0) {
                likes.changeLikeCount(postId, -1);
            }
        }
    }
}
