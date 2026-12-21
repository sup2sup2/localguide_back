package com.masil.localpost.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.localpost.dto.CommentCreate;
import com.masil.localpost.dto.CommentRow;

@Mapper
public interface CommentDao {
    List<CommentRow> findComments(@Param("postId") long postId);

    Optional<CommentRow> findComment(@Param("commentId") long commentId);

    void insertComment(CommentCreate comment);

    void deleteComment(@Param("commentId") long commentId);
}
