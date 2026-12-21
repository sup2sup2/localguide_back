package com.masil.content.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.TourSpotDetail;
import com.masil.content.dto.TourSpotSyncState;
import com.masil.content.dto.TourSpotUpsert;

@Mapper
public interface TourSpotDao {
    Optional<TourSpotDetail> findVisibleDetail(@Param("spotId") long spotId);

    Optional<String> findRegionCodeByContentId(@Param("contentId") String contentId);

    void updateOverviewIfEmpty(@Param("spotId") long spotId, @Param("overview") String overview);

    List<String> findExistingContentIds(@Param("contentIds") List<String> contentIds);

    void upsertSpots(@Param("spots") List<TourSpotUpsert> spots);

    List<TourSpotSyncState> findSyncStates(@Param("contentIds") List<String> contentIds);

    int hideSpots(@Param("contentIds") List<String> contentIds);
}
