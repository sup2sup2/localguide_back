package com.masil.guide.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.guide.dto.GuideApplicationRow;
import com.masil.guide.dto.MyGuideApplicationResponse;

@Mapper
public interface GuideApplicationDao {
    void insertApplication(@Param("recruitId") long recruitId, @Param("userId") long userId,
                           @Param("message") String message);

    void reapply(@Param("applicationId") long applicationId, @Param("message") String message);

    void updateStatus(@Param("applicationId") long applicationId, @Param("status") String status);

    Optional<GuideApplicationRow> findById(@Param("applicationId") long applicationId);

    Optional<GuideApplicationRow> findByUser(@Param("recruitId") long recruitId, @Param("userId") long userId);

    List<GuideApplicationRow> findByRecruit(@Param("recruitId") long recruitId);

    int countApproved(@Param("recruitId") long recruitId);

    List<MyGuideApplicationResponse> findMine(@Param("userId") long userId, @Param("now") LocalDateTime now);
}
