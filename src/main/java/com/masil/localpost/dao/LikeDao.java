package com.masil.localpost.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LikeDao {
    boolean existsLike(@Param("postId") long postId, @Param("userId") long userId);

    void insertLike(@Param("postId") long postId, @Param("userId") long userId);

    /** 지운 행 수를 돌려줍니다. */
    int deleteLike(@Param("postId") long postId, @Param("userId") long userId);

    void changeLikeCount(@Param("postId") long postId, @Param("change") int change);

    /** 회원이 좋아요를 누른 글, 직접 쓴 글, 댓글을 단 글의 ID입니다. 잠그는 순서를 맞추도록 글 번호 순입니다. */
    List<Long> findPostIdsToLock(@Param("userId") long userId);

    /** 회원이 좋아요를 누른 글의 ID입니다. 잠금 읽기라 스냅숏보다 늦게 커밋된 좋아요도 봅니다. */
    List<Long> findLikedPostIdsForUpdate(@Param("userId") long userId);
}
