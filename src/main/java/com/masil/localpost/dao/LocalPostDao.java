package com.masil.localpost.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.localpost.dto.LocalPostRow;
import com.masil.localpost.dto.LocalPostUpdate;

@Mapper
public interface LocalPostDao {
    Optional<LocalPostRow> findPost(@Param("postId") long postId);

    Optional<LocalPostRow> findPostForUpdate(@Param("postId") long postId);

    void insertPost(@Param("userId") long userId, @Param("regionCode") String regionCode,
                    @Param("postType") String postType, @Param("post") LocalPostUpdate post);

    void updatePost(@Param("postId") long postId, @Param("post") LocalPostUpdate post);

    void deletePost(@Param("postId") long postId);

    List<Long> findImageFileIds(@Param("postId") long postId);

    boolean existsImageOfOtherPost(@Param("postId") long postId, @Param("fileIds") List<Long> fileIds);

    void deleteImages(@Param("postId") long postId);

    void insertImages(@Param("postId") long postId, @Param("fileIds") List<Long> fileIds);
}
