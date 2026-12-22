package com.masil.localpost.service;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.localpost.dao.LikeDao;

import lombok.RequiredArgsConstructor;

/**
 * 탈퇴하는 회원이 좋아요를 누른 글을 새 트랜잭션에서 읽습니다.
 * 탈퇴 트랜잭션은 회원 행을 잠그기 전에 스냅숏을 만들어, 그사이 누른 좋아요를 보지 못합니다. 그 좋아요는 회원과 함께
 * 지워지지만 글의 좋아요 수는 줄지 않습니다. 잠금 읽기로 읽으면 글 → 좋아요 순서로 잠그는 {@link LikeService#toggle}과 교착합니다.
 */
@Component
@RequiredArgsConstructor
class LikedPostReader {
    private final LikeDao likes;

    /** 회원 행을 잠근 뒤에 부르면 더 늘어나지 않습니다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, readOnly = true)
    public List<Long> findPostIds(long userId) {
        return likes.findLikedPostIds(userId);
    }
}
