package com.masil.localpost.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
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

    /**
     * 회원 탈퇴용입니다. 탈퇴하면 좋아요 수가 줄거나 지워질 글(좋아요를 누른 글과 직접 쓴 글)과 댓글이 지워질 글의 ID를
     * 글 번호 순으로 읽습니다.
     */
    public List<Long> findPostIdsToLock(long userId) {
        return likes.findPostIdsToLock(userId);
    }

    /**
     * 회원 탈퇴용입니다. {@link #findPostIdsToLock}의 글을 순서대로 잠급니다. 탈퇴가 다른 잠금을 쥔 채 글을 기다리지 않도록
     * 탈퇴 트랜잭션의 맨 처음에 부릅니다. 잠금 읽기만 하므로 스냅숏을 만들지 않습니다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockPosts(List<Long> postIds) {
        postIds.forEach(posts::findPostForUpdate);
    }

    /**
     * 회원 탈퇴용입니다. 회원이 누른 좋아요를 모두 취소합니다. 회원 행을 먼저 잠근 트랜잭션에서 부릅니다.
     * 잠근 뒤에는 이 회원의 좋아요가 늘지 않습니다(FK 확인이 회원 행 잠금을 기다림).
     * <p>
     * 탈퇴 트랜잭션의 스냅숏은 회원 행을 잠그기 전에 생겨, 그사이 누른 좋아요는 일반 읽기에 보이지 않습니다. 그 좋아요도 회원과
     * 함께 지워지므로 빠뜨리면 글의 좋아요 수가 어긋납니다. 그래서 잠금 읽기로 최신 좋아요를 읽습니다. 새 트랜잭션에서 읽으면
     * 탈퇴 한 건이 DB 연결을 두 개 써서, 동시 탈퇴가 연결 풀만큼 겹칠 때 모두 멈춥니다.
     * <p>
     * 좋아요를 잠근 채 글을 잠그므로 {@link #toggle}과 순서가 반대이지만, 글은 대부분 {@link #lockPosts}로 이미 잠갔습니다.
     * 글 ID를 읽은 뒤에 누른 좋아요가 있고, 같은 순간 회원 번호가 이웃한 회원이 바로 그 글에 좋아요를 누를 때만 교착할 수 있으며
     * InnoDB가 한쪽을 롤백합니다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelAll(long userId) {
        for (long postId : likes.findLikedPostIdsForUpdate(userId)) {
            // 실제로 지운 만큼만 줄입니다.
            if (posts.findPostForUpdate(postId).isPresent() && likes.deleteLike(postId, userId) > 0) {
                likes.changeLikeCount(postId, -1);
            }
        }
    }
}
