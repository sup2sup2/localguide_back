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

    List<Long> findLikedPostIds(@Param("userId") long userId);
}
