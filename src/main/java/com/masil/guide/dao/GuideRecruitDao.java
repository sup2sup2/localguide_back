package com.masil.guide.dao;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.file.dto.ImageOrder;
import com.masil.guide.dto.GuideRecruitImageRow;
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

    List<Long> findImageFileIds(@Param("recruitId") long recruitId);

    List<ImageOrder> findImageOrders(@Param("recruitId") long recruitId);

    /** 여러 글의 사진을 글마다 사진 순서대로 읽습니다. recruitIds는 비어 있으면 안 됩니다. */
    List<GuideRecruitImageRow> findImages(@Param("recruitIds") Collection<String> recruitIds);

    boolean existsImageOfOtherRecruit(@Param("recruitId") long recruitId, @Param("fileIds") List<Long> fileIds);

    void deleteImages(@Param("recruitId") long recruitId, @Param("fileIds") List<Long> fileIds);

    /** 새 순서 값은 이 글에서 쓰지 않은 값이어야 합니다({@link com.masil.file.domain.ImageChanges}). */
    void updateImageOrders(@Param("recruitId") long recruitId, @Param("images") List<ImageOrder> images);

    void insertImages(@Param("recruitId") long recruitId, @Param("images") List<ImageOrder> images);
}
