package com.masil.guide.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.guide.dto.GuideRecruitItem;
import com.masil.guide.dto.GuideRecruitRow;
import com.masil.guide.dto.GuideRecruitSearchCondition;
import com.masil.guide.dto.GuideRecruitWrite;

/** now는 모임 일시가 지난 글을 마감으로 읽는 기준 시각입니다. */
@Mapper
public interface GuideRecruitDao {
    void insertRecruit(@Param("userId") long userId, @Param("regionCode") String regionCode,
                       @Param("recruit") GuideRecruitWrite recruit);

    List<GuideRecruitItem> findRecruits(@Param("condition") GuideRecruitSearchCondition condition,
                                        @Param("now") LocalDateTime now);

    long countRecruits(@Param("condition") GuideRecruitSearchCondition condition, @Param("now") LocalDateTime now);

    List<GuideRecruitItem> findMine(@Param("userId") long userId, @Param("now") LocalDateTime now);

    Optional<GuideRecruitRow> findRecruit(@Param("recruitId") long recruitId, @Param("now") LocalDateTime now);

    Optional<GuideRecruitRow> findRecruitForUpdate(@Param("recruitId") long recruitId,
                                                   @Param("now") LocalDateTime now);

    List<Long> findUpcomingIdsByUserForUpdate(@Param("userId") long userId, @Param("now") LocalDateTime now);

    void updateRecruit(@Param("recruitId") long recruitId, @Param("recruit") GuideRecruitWrite recruit);

    void updateStatus(@Param("recruitId") long recruitId, @Param("status") String status);
}
