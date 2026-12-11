package com.masil.content.dao;

import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.TourSpotDetail;

@Mapper
public interface TourSpotDao {
    Optional<TourSpotDetail> findVisibleDetail(@Param("spotId") long spotId);

    void updateOverviewIfEmpty(@Param("spotId") long spotId, @Param("overview") String overview);
}
